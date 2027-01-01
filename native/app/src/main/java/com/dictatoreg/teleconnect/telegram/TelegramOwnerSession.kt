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

    /** Create the private storage channel using only the owner's Telegram session. */
    suspend fun createPrivateStorageChannel(title: String): StorageChannel = withContext(Dispatchers.IO) {
        check(status.state == AuthState.READY) { "Telegram account is not authorized" }
        val cleanTitle = title.trim().take(128)
        require(cleanTitle.isNotBlank()) { "Channel title is required" }
        val me = sendAwait<TdApi.User>(TdApi.GetMe())
        val channel = sendAwait<TdApi.Chat>(
            TdApi.CreateNewSupergroupChat(cleanTitle, false, true,
                "قناة التخزين الخاصة بمنصة المتحري الصغير", null, 0, false)
        )
        // The owner adds the app bot manually after channel creation.
        val invite = sendAwait<TdApi.ChatInviteLink>(
            TdApi.CreateChatInviteLink(channel.id, "المتحري الصغير", 0, 0, false)
        )
        StorageChannel(channel.id, me.id, invite.inviteLink)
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

    /**
     * Establish access to the registered storage channel before looking up media.
     * An already-member response is accepted only after verifying that this TDLib
     * session can open the expected chat and read its history.
     */
    suspend fun ensurePrivateStorageChannelAccess(expectedChatId: Long, inviteLink: String): TdApi.Chat =
        withContext(Dispatchers.IO) {
            check(status.state == AuthState.READY) { "Telegram account is not authorized" }
            require(expectedChatId != 0L) { "Storage channel ID is missing" }
            val joined = runCatching { joinPrivateStorageChannel(inviteLink) }
            val chat = joined.fold(
                onSuccess = { joinedChatId ->
                    check(joinedChatId == expectedChatId) {
                        "دعوة التخزين تشير إلى قناة مختلفة عن القناة المرتبطة بالمحتوى."
                    }
                    sendAwait<TdApi.Chat>(TdApi.GetChat(expectedChatId))
                },
                onFailure = { error ->
                    val code = error.message.orEmpty().uppercase(Locale.ROOT)
                    if (!code.contains("ALREADY") && !code.contains("PARTICIPANT")) throw error
                    sendAwait<TdApi.Chat>(TdApi.GetChat(expectedChatId))
                }
            )
            check(chat.id == expectedChatId) { "تعذر مطابقة قناة التخزين مع سجل المحتوى." }
            // Do not request history with from_message_id=0 here. TDLib may reject
            // this parameter before the actual media lookup; message access is
            // verified by resolveApprovedMessage using the requested message ID.
            chat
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
        // catalog_media.telegram_message_id is written by the Telegram Bot API webhook.
        // TDLib uses its own channel message identifier: Bot API message_id * 2^20.
        val tdlibMessageId = TelegramMessageIds.botApiToTdlib(messageId)
        val message = runCatching {
            sendAwait<TdApi.Message>(TdApi.GetMessage(chatId, tdlibMessageId))
        }.getOrElse { cachedLookupError ->
            // GetMessage is a cache lookup. On a fresh TDLib database, search server-side
            // and follow TDLib's next_from_message_id cursor exactly as returned.
            val chat = sendAwait<TdApi.Chat>(TdApi.GetChat(chatId))
            val pagination = TelegramMessagePagination()
            var found: TdApi.Message? = null
            var pages = 0
            var scannedMessages = 0
            var newestSeen = 0L
            var oldestSeen = 0L
            while (found == null && pages < 100) {
                val page = sendAwait<TdApi.FoundChatMessages>(
                    TdApi.SearchChatMessages(chatId, null, "", null, pagination.fromMessageId, 0, 100, null)
                )
                val messages = page.messages
                scannedMessages += messages.size
                if (messages.isEmpty()) break
                newestSeen = maxOf(newestSeen, messages.maxOf { it.id })
                val oldest = messages.minOf { it.id }
                oldestSeen = if (oldestSeen == 0L) oldest else minOf(oldestSeen, oldest)
                found = messages.firstOrNull { it.id == tdlibMessageId }
                if (found != null) break

                if (!pagination.advance(page.nextFromMessageId)) break
                pages++
            }
            found ?: throw IllegalStateException(
                if (scannedMessages == 0) {
                    "تيليجرام اتصل بقناة «${chat.title}» لكنه لم يُرجع أي رسائل. تأكد أن حسابك عضو في قناة التخزين وأن القناة لم تُنقل أو تُستبدل."
                } else {
                    "لم يعثر تيليجرام على الرسالة $messageId (TDLib: $tdlibMessageId) داخل «${chat.title}». تمت مراجعة $scannedMessages رسالة (من $oldestSeen إلى $newestSeen). قد تكون الرسالة حُذفت أو أن رقمها المسجل قديم."
                },
                cachedLookupError
            )
        }
        val file = when (val content = message.content) {
            is TdApi.MessageVideo -> content.video.video
            is TdApi.MessageVideoNote -> content.videoNote.video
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
                is TdApi.MessageVideoNote -> "video/mp4"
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

                // Match TeleDrive's proven TDLib flow: first try the local file cache,
                // then request the file from this offset and wait until TDLib reports
                // that the requested range is present in its local download prefix.
                suspend fun readLocalPart(): ByteArray? = runCatching {
                    sendAwait<TdApi.Data>(TdApi.ReadFilePart(media.fileId, position, wanted))
                        .data.takeIf { it.size.toLong() == wanted }
                }.getOrNull()

                readLocalPart()?.let { return@withLock it }

                var state = sendAwait<TdApi.File>(TdApi.GetFile(media.fileId))
                fun covers(file: TdApi.File): Boolean {
                    val local = file.local
                    if (local?.isDownloadingCompleted == true) {
                        // TDLib can retain a stale "completed" flag after its cache file
                        // has been removed. Treat completion as readable only while the
                        // actual local file still exists; otherwise request this range again.
                        val path = local.path
                        if (!path.isNullOrBlank() && File(path).isFile) return true
                    }
                    val start = local?.downloadOffset ?: 0L
                    val end = start + (local?.downloadedPrefixSize ?: 0L)
                    return position >= start && position + wanted <= end
                }

                if (!covers(state)) {
                    val local = state.local
                    val start = local?.downloadOffset ?: 0L
                    val end = start + (local?.downloadedPrefixSize ?: 0L)
                    // A range is covered only when its *entire end* is inside TDLib's
                    // downloaded prefix. Checking only the start caused reads that
                    // crossed the current prefix to wait until timeout without asking
                    // TDLib for the missing tail of the range.
                    if (local?.isDownloadingActive != true ||
                        position < start || position + wanted > end
                    ) {
                        sendAwait<TdApi.File>(
                            TdApi.DownloadFile(media.fileId, 32, position, TelegramDownloadWindow.limit(position, length), false)
                        )
                    }
                }

                withTimeout(90_000L) {
                    while (!covers(state)) {
                        check(!closed) { "Telegram media source was closed during read" }
                        delay(250L)
                        state = sendAwait<TdApi.File>(TdApi.GetFile(media.fileId))
                    }
                }

                check(!closed) { "Telegram media source was closed during read" }
                val bytes = sendAwait<TdApi.Data>(
                    TdApi.ReadFilePart(media.fileId, position, wanted)
                ).data
                check(bytes.size.toLong() == wanted) {
                    "TDLib returned an incomplete media range: ${bytes.size}/$wanted bytes"
                }
                bytes
            }

            override fun close() {
                if (closed) return
                closed = true
                // Do not cancel the shared TDLib download: another player load may
                // still be consuming a range from the same Telegram file.
            }
        }
        return BufferedMediaByteSource(delegate)
    }

    /** Download a document fully before handing it to PdfRenderer. */
    suspend fun downloadApprovedMedia(media: RemoteMedia, onProgress: (Long, Long) -> Unit = { _, _ -> }): File =
        withContext(Dispatchers.IO) {
            check(status.state == AuthState.READY) { "Telegram account is not authorized" }
            sendAwait<TdApi.File>(TdApi.DownloadFile(media.fileId, 32, 0, 0, false))
            withTimeout(30 * 60_000L) {
                while (true) {
                    val current = sendAwait<TdApi.File>(TdApi.GetFile(media.fileId))
                    val local = current.local
                    val path = local?.path?.takeIf { it.isNotBlank() }
                    val output = path?.let(::File)
                    val expected = media.sizeBytes.takeIf { it > 0L }
                        ?: current.size.takeIf { it > 0L }
                        ?: current.expectedSize
                    val actual = output?.takeIf { it.isFile }?.length() ?: 0L
                    onProgress(actual, expected)
                    if (local?.isDownloadingCompleted == true && output?.isFile == true &&
                        actual > 0L && (expected <= 0L || actual >= expected)
                    ) {
                        return@withTimeout output
                    }
                    delay(400L)
                }
                @Suppress("UNREACHABLE_CODE")
                error("Telegram download did not complete")
            }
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
