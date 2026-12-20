package com.dictatoreg.teleconnect.telegram

import android.content.Context
import android.os.Build
import com.dictatoreg.teleconnect.BuildConfig
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/** TeleConnect-owned adapter over TDLib; no TDLib object escapes this package. */
class TelegramOwnerSession(context: Context) {
    enum class AuthState { STOPPED, INITIALIZING, WAITING_FOR_PHONE, WAITING_FOR_CODE, WAITING_FOR_PASSWORD, READY, CLOSED, FAILED }
    data class Status(val state: AuthState, val detail: String? = null)
    data class RemoteMedia(
        val chatId: Long, val messageId: Long, val fileId: Int,
        val fileName: String?, val mimeType: String?, val sizeBytes: Long
    )

    private val appContext = context.applicationContext
    private val credentialStore = TelegramCredentialsStore(appContext)
    private val sessionDir = File(appContext.filesDir, "teleconnect-tdlib")
    @Volatile private var client: Client? = null
    @Volatile private var apiCredentials: TelegramCredentialsStore.Credentials? = null
    @Volatile private var parametersConfigured = false
    @Volatile var status: Status = Status(AuthState.STOPPED)
        private set
    var onStatusChanged: ((Status) -> Unit)? = null

    fun start(apiId: Int, apiHash: String) {
        require(apiId > 0 && apiHash.isNotBlank())
        val credentials = TelegramCredentialsStore.Credentials(apiId, apiHash)
        credentialStore.save(credentials)
        apiCredentials = credentials
        if (client != null) return
        setStatus(AuthState.INITIALIZING)
        sessionDir.mkdirs()
        client = Client.create(
            { update -> handleUpdate(update) },
            { error -> setStatus(AuthState.FAILED, error.message ?: "TDLib update error") },
            { error -> setStatus(AuthState.FAILED, error.message ?: "TDLib client error") }
        )
    }

    fun startSavedSession(): Boolean {
        val credentials = credentialStore.load() ?: return false
        start(credentials.apiId, credentials.apiHash)
        return true
    }

    fun submitPhone(phone: String) {
        require(phone.matches(Regex("^\\+[1-9][0-9]{6,14}$")))
        send(TdApi.SetAuthenticationPhoneNumber(phone, TdApi.PhoneNumberAuthenticationSettings()))
    }

    fun submitCode(code: String) {
        require(code.matches(Regex("^[0-9]{3,10}$")))
        send(TdApi.CheckAuthenticationCode(code))
    }

    fun submitPassword(password: String) {
        require(password.isNotBlank())
        send(TdApi.CheckAuthenticationPassword(password))
    }

    /** Call only with a row returned by the owner-only approved queue endpoint. */
    suspend fun resolveApprovedMessage(chatId: Long, messageId: Long): RemoteMedia = withContext(Dispatchers.IO) {
        check(status.state == AuthState.READY) { "Owner Telegram session is not authorized" }
        val message = sendAwait<TdApi.Message>(TdApi.GetMessage(chatId, messageId))
        val file = when (val content = message.content) {
            is TdApi.MessageVideo -> content.video.video
            is TdApi.MessageDocument -> content.document.document
            is TdApi.MessageAnimation -> content.animation.animation
            is TdApi.MessageAudio -> content.audio.audio
            is TdApi.MessageVoiceNote -> content.voiceNote.voice
            else -> error("Approved Telegram message has no supported media file")
        }
        RemoteMedia(
            chatId, messageId, file.id,
            when (val content = message.content) {
                is TdApi.MessageVideo -> content.video.fileName
                is TdApi.MessageDocument -> content.document.fileName
                is TdApi.MessageAnimation -> content.animation.fileName
                is TdApi.MessageAudio -> content.audio.fileName
                else -> null
            },
            when (val content = message.content) {
                is TdApi.MessageVideo -> content.video.mimeType
                is TdApi.MessageDocument -> content.document.mimeType
                is TdApi.MessageAnimation -> content.animation.mimeType
                is TdApi.MessageAudio -> content.audio.mimeType
                else -> null
            },
            file.size
        )
    }

    /** Full local import path; resumable byte-range streaming is the next adapter layer. */
    suspend fun downloadApprovedMedia(media: RemoteMedia, onProgress: (Long, Long) -> Unit = {}): File =
        withContext(Dispatchers.IO) {
            check(status.state == AuthState.READY) { "Owner Telegram session is not authorized" }
            val downloaded = sendAwait<TdApi.File>(TdApi.DownloadFile(media.fileId, 32, 0, 0, true))
            val path = downloaded.local?.path?.takeIf { it.isNotBlank() }
                ?: error("TDLib did not return a local file path")
            val output = File(path)
            check(output.exists() && output.length() > 0L) { "Telegram download did not produce a file" }
            onProgress(output.length(), media.sizeBytes)
            output
        }

    suspend fun requestRange(fileId: Int, offset: Long, limit: Long) = withContext(Dispatchers.IO) {
        require(offset >= 0 && limit > 0)
        sendAwait<TdApi.File>(TdApi.DownloadFile(fileId, 32, offset, limit, false))
    }

    suspend fun readRange(fileId: Int, offset: Long, count: Int): ByteArray = withContext(Dispatchers.IO) {
        require(offset >= 0 && count > 0)
        sendAwait<TdApi.FilePart>(TdApi.ReadFilePart(fileId, offset, count)).data
    }

    fun logout() {
        val active = client ?: return
        active.send(TdApi.LogOut()) { }
        active.send(TdApi.Close()) { }
        client = null
        parametersConfigured = false
        credentialStore.clearCredentials()
        setStatus(AuthState.CLOSED)
    }

    private fun handleUpdate(update: TdApi.Object) {
        if (update is TdApi.UpdateAuthorizationState) {
            when (val auth = update.authorizationState) {
                is TdApi.AuthorizationStateWaitTdlibParameters -> configureParameters()
                is TdApi.AuthorizationStateWaitPhoneNumber -> setStatus(AuthState.WAITING_FOR_PHONE)
                is TdApi.AuthorizationStateWaitCode -> setStatus(AuthState.WAITING_FOR_CODE, auth.codeInfo.phoneNumber)
                is TdApi.AuthorizationStateWaitPassword -> setStatus(AuthState.WAITING_FOR_PASSWORD, auth.passwordHint)
                is TdApi.AuthorizationStateReady -> setStatus(AuthState.READY)
                is TdApi.AuthorizationStateClosed -> setStatus(AuthState.CLOSED)
                else -> Unit
            }
        }
    }

    private fun configureParameters() {
        if (parametersConfigured) return
        val credentials = apiCredentials ?: credentialStore.load() ?: run {
            setStatus(AuthState.FAILED, "Telegram API credentials are missing")
            return
        }
        val params = TdApi.SetTdlibParameters().apply {
            useTestDc = false
            databaseDirectory = File(sessionDir, "database").absolutePath
            filesDirectory = File(sessionDir, "files").absolutePath
            databaseEncryptionKey = credentialStore.databaseKey()
            useFileDatabase = true
            useChatInfoDatabase = true
            useMessageDatabase = true
            useSecretChats = false
            apiId = credentials.apiId
            apiHash = credentials.apiHash
            systemLanguageCode = Locale.getDefault().toLanguageTag()
            deviceModel = Build.MANUFACTURER + " " + Build.MODEL
            systemVersion = "Android " + Build.VERSION.RELEASE
            applicationVersion = BuildConfig.VERSION_NAME
        }
        send(params) { result ->
            if (result is TdApi.Error) setStatus(AuthState.FAILED, result.message)
            else parametersConfigured = true
        }
    }

    private fun <T : TdApi.Object> send(function: TdApi.Function<T>, callback: (T) -> Unit = {}) {
        val active = client ?: error("TDLib client has not started")
        active.send(function) { result ->
            if (result is TdApi.Error) setStatus(AuthState.FAILED, result.message)
            else {
                @Suppress("UNCHECKED_CAST")
                callback(result as T)
            }
        }
    }

    private suspend fun <T : TdApi.Object> sendAwait(function: TdApi.Function<T>): T {
        val active = client ?: error("TDLib client has not started")
        val deferred = CompletableDeferred<T>()
        active.send(function) { result ->
            if (result is TdApi.Error) deferred.completeExceptionally(IllegalStateException(result.message))
            else {
                @Suppress("UNCHECKED_CAST")
                deferred.complete(result as T)
            }
        }
        return withTimeout(60_000) { deferred.await() }
    }

    private fun setStatus(state: AuthState, detail: String? = null) {
        status = Status(state, detail)
        onStatusChanged?.invoke(status)
    }
}
