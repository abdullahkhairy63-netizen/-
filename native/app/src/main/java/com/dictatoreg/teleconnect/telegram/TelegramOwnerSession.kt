package com.dictatoreg.teleconnect.telegram

import android.content.Context
import android.os.Build
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.dictatoreg.teleconnect.player.stream.BufferedMediaByteSource
import com.dictatoreg.teleconnect.player.stream.MediaByteSource
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/** Per-install Telegram account session. TDLib database and credentials remain on this device. */
class TelegramUserSession(context: Context) {
    enum class AuthState { STOPPED, INITIALIZING, WAITING_FOR_PHONE, WAITING_FOR_CODE, WAITING_FOR_PASSWORD, READY, CLOSED, FAILED }
    data class Status(val state: AuthState, val detail: String? = null)
    data class RemoteMedia(
        val chatId: Long, val messageId: Long, val fileId: Int,
        val fileName: String?, val mimeType: String?, val sizeBytes: Long
    )
    data class StorageChannel(val chatId: Long, val telegramUserId: Long, val inviteLink: String)

    private val appContext = context.applicationContext
    private val credentialStore = TelegramCredentialsStore(appContext)
    private val sessionDir = File(appContext.filesDir, "telegram-user-tdlib")
    private val telegramReadMutex = Mutex()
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

    fun loadPendingStorageChannel(): StorageChannel? = credentialStore.loadPendingStorageChannel()

    fun clearPendingStorageChannel() = credentialStore.clearPendingStorageChannel()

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

    /** Return the authenticated Telegram identity from this device's local TDLib session. */
    suspend fun currentTelegramUserId(): Long = withContext(Dispatchers.IO) {
        check(status.state == AuthState.READY) { "Telegram account is not authorized" }
        sendAwait<TdApi.User>(TdApi.GetMe()).id
    }

    /**
     * Create the private platform channel under the signed-in user's Telegram account,
     * grant the platform bot only the channel-post permissions it needs, and issue a viewer invite.
     */
    suspend fun createPrivateStorageChannel(title: String, botUsername: String): StorageChannel =
        withContext(Dispatchers.IO) {
            check(status.state == AuthState.READY) { "Telegram account is not authorized" }
            val cleanTitle = title.trim().take(128)
            val cleanBot = botUsername.trim().removePrefix("@")
            require(cleanTitle.isNotBlank()) { "Channel title is required" }
            require(cleanBot.matches(Regex("[A-Za-z0-9_]{5,32}"))) { "Invalid bot username" }
            val me = sendAwait<TdApi.User>(TdApi.GetMe())
            val channel = sendAwait<TdApi.Chat>(
                TdApi.CreateNewSupergroupChat(
                    cleanTitle,
                    false,
                    true,
                    "قناة التخزين الخاصة بمنصة المتحري الصغير",
                    null,
                    0,
                    false
                )
            )
            // Save a usable invite and channel identity before attempting bot setup.
            // If Telegram rejects the bot operation, the owner can add it manually and retry
            // verification without ever creating another channel.
            val invite = sendAwait<TdApi.ChatInviteLink>(
                TdApi.CreateChatInviteLink(channel.id, "مشاهدو المتحري الصغير", 0, 0, false)
            )
            val pending = StorageChannel(channel.id, me.id, invite.inviteLink)
            credentialStore.savePendingStorageChannel(pending)

            // Best effort only. The owner may add/promote the bot manually later.
            runCatching {
                val botChat = sendAwait<TdApi.Chat>(TdApi.SearchPublicChat(cleanBot))
                val botUser = sendAwait<TdApi.User>(TdApi.GetUser(botChat.id))
                val addResult = sendAwait<TdApi.FailedToAddMembers>(
                    TdApi.AddChatMember(channel.id, botUser.id, 0)
                )
                check(addResult.failedToAddMembers.isEmpty()) {
                    "Telegram could not add the platform bot to the private storage channel"
                }
                val botRights = TdApi.ChatAdministratorRights(
                    false, false, true, true, false,
                    false, false, false, false, false,
                    false, false, false, false, false, false
                )
                val botStatus = TdApi.ChatMemberStatusAdministrator("", false, botRights)
                sendAwait<TdApi.Ok>(
                    TdApi.SetChatMemberStatus(channel.id, TdApi.MessageSenderUser(botUser.id), botStatus)
                )
            }
            pending
        }

    /** Join the private storage channel on this viewer's own Telegram account. */
    suspend fun joinPrivateStorageChannel(inviteLink: String): Long = withContext(Dispatchers.IO) {
        check(status.state == AuthState.READY) { "Telegram account is not authorized" }
        val link = inviteLink.trim()
        require(link.startsWith("https://t.me/") || link.startsWith("https://telegram.me/")) {
            "A valid Telegram invite link is required"
        }
        sendAwait<TdApi.Chat>(TdApi.JoinChatByInviteLink(link)).id
    }

    /** Join a public storage channel by its @username when membership is required. */
    suspend fun joinPublicStorageChannel(username: String): Long = withContext(Dispatchers.IO) {
        check(status.state == AuthState.READY) { "Telegram account is not authorized" }
        val normalized = username.trim().removePrefix("@")
        require(normalized.matches(Regex("[A-Za-z0-9_]{5,32}"))) { "Invalid public channel username" }
        val found = sendAwait<TdApi.Chat>(TdApi.SearchPublicChat(normalized))
        sendAwait<TdApi.Ok>(TdApi.JoinChat(found.id))
        found.id
    }

    /** Resolve a Telegram message using this device's own signed-in account. The account must have access to the private storage channel. */
    suspend fun resolveApprovedMessage(chatId: Long, messageId: Long): RemoteMedia = withContext(Dispatchers.IO) {
        check(status.state == AuthState.READY) { "Telegram account is not authorized" }
        val message = runCatching {
            sendAwait<TdApi.Message>(TdApi.GetMessage(chatId, messageId))
        }.getOrElse { cachedLookupError ->
            // A fresh viewer session may not have this channel post in its local TDLib cache.
            // Fetch the history window around the exact message ID before resolving media.
            val history = sendAwait(TdApi.GetChatHistory(chatId, messageId, 0, 2, false))
            history.messages.firstOrNull { it.id == messageId } ?: throw cachedLookupError
        }
        val file = when (val content = message.content) {
            is TdApi.MessageVideo -> content.video.video
            is TdApi.MessageDocument -> content.document.document
            is TdApi.MessageAnimation -> content.animation.animation
            is TdApi.MessageAudio -> content.audio.audio
            is TdApi.MessageVoiceNote -> content.voiceNote.voice
            is TdApi.MessagePhoto -> content.photo.sizes.maxByOrNull { it.width.toLong() * it.height }?.photo
                ?: error("Approved Telegram photo has no downloadable size")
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
                is TdApi.MessagePhoto -> "image/jpeg"
                else -> null
            },
            file.size
        )
    }

    /**
     * Opens a Telegram media file as a bounded, random-access source for direct playback on this device.
     * TDLib downloads only the requested window; it does not copy the whole video
     * into the app's media folder before playback.
     */
    fun openApprovedMediaByteSource(media: RemoteMedia): MediaByteSource {
        check(status.state == AuthState.READY) { "Telegram account is not authorized" }
        val delegate = object : MediaByteSource {
            @Volatile private var closed = false
            private var totalSize = -1L

            override suspend fun size(): Long {
                check(!closed) { "Telegram media source is closed" }
                if (totalSize > 0L) return totalSize
                val file = sendAwait<TdApi.File>(TdApi.GetFile(media.fileId))
                totalSize = file.size.takeIf { it > 0L } ?: file.expectedSize
                check(totalSize > 0L) { "Telegram did not report a valid media size" }
                return totalSize
            }

            override suspend fun read(position: Long, count: Int): ByteArray = telegramReadMutex.withLock {
                check(!closed) { "Telegram media source is closed" }
                require(position >= 0L && count >= 0)
                if (count == 0) return ByteArray(0)
                val length = size()
                if (position >= length) return ByteArray(0)
                val wanted = minOf(count.toLong(), length - position)

                // TeleDrive requests the required range, then reads it through TDLib.
                // This avoids treating a sparse/partial cache file as a complete file.
                val current = sendAwait<TdApi.File>(TdApi.GetFile(media.fileId))
                val local = current.local
                val availableStart = local?.downloadOffset ?: 0L
                val availableEnd = availableStart + (local?.downloadedPrefixSize ?: 0L)
                val alreadyAvailable = local?.isDownloadingCompleted == true ||
                    (position >= availableStart && position + wanted <= availableEnd)
                if (!alreadyAvailable) {
                    sendAwait<TdApi.File>(
                        TdApi.DownloadFile(media.fileId, 32, position, wanted, false)
                    )
                    withTimeout(30_000L) {
                        while (true) {
                            check(!closed) { "Telegram media source was closed during read" }
                            val state = sendAwait<TdApi.File>(TdApi.GetFile(media.fileId))
                            val part = state.local
                            val from = part?.downloadOffset ?: 0L
                            val to = from + (part?.downloadedPrefixSize ?: 0L)
                            if (part?.isDownloadingCompleted == true ||
                                (position >= from && position + wanted <= to)) break
                            delay(250L)
                        }
                    }
                }
                check(!closed) { "Telegram media source was closed during read" }
                val part = sendAwait(TdApi.ReadFilePart(media.fileId, position, wanted))
                check(part.data.isNotEmpty()) { "TDLib returned an empty media range" }
                return part.data
            }

            override fun close() {
                if (closed) return
                closed = true
                runCatching {
                    client?.send(TdApi.CancelDownloadFile(media.fileId, false)) { }
                }
            }
        }
        return BufferedMediaByteSource(delegate)
    }

    /** Full local import path; resumable byte-range streaming is the next adapter layer. */
    suspend fun downloadApprovedMedia(media: RemoteMedia, onProgress: (Long, Long) -> Unit = { _, _ -> }): File =
        withContext(Dispatchers.IO) {
            check(status.state == AuthState.READY) { "Telegram account is not authorized" }
            val downloaded = sendAwait<TdApi.File>(TdApi.DownloadFile(media.fileId, 32, 0, 0, true))
            val path = downloaded.local?.path?.takeIf { it.isNotBlank() }
                ?: error("TDLib did not return a local file path")
            val output = File(path)
            check(output.exists() && output.length() > 0L) { "Telegram download did not produce a file" }
            onProgress(output.length(), media.sizeBytes)
            output
        }

    fun logout() {
        val active = client ?: return
        active.send(TdApi.LogOut()) {
            active.send(TdApi.Close()) { sessionDir.deleteRecursively() }
        }
        client = null
        parametersConfigured = false
        credentialStore.clearCredentials()
        credentialStore.clearDatabaseKey()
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
            applicationVersion = "0.1.0"
        }
        send(params) { result ->
            if (result.getConstructor() == TdApi.Error.CONSTRUCTOR) setStatus(AuthState.FAILED, (result as TdApi.Error).message)
            else parametersConfigured = true
        }
    }

    private fun <T : TdApi.Object> send(function: TdApi.Function<T>, callback: (T) -> Unit = {}) {
        val active = client ?: error("TDLib client has not started")
        active.send(function) { result ->
            if (result.getConstructor() == TdApi.Error.CONSTRUCTOR) setStatus(AuthState.FAILED, (result as TdApi.Error).message)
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
            if (result.getConstructor() == TdApi.Error.CONSTRUCTOR) deferred.completeExceptionally(IllegalStateException((result as TdApi.Error).message))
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
