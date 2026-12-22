package com.dictatoreg.teleconnect

import android.os.Bundle
import android.net.Uri
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

private data class StaffSession(val token: String, val username: String, val role: String)

private object StaffSessionStore {
    private const val alias = "teleconnect_staff_session"
    private fun key(): javax.crypto.SecretKey {
        val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? javax.crypto.SecretKey)?.let { return it }
        return javax.crypto.KeyGenerator.getInstance(
            android.security.keystore.KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore"
        ).apply {
            init(android.security.keystore.KeyGenParameterSpec.Builder(alias,
                android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun save(context: Context, session: StaffSession): Boolean = runCatching {
            val data = JSONObject().put("token", session.token).put("username", session.username).put("role", session.role)
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key())
            val bytes = cipher.iv + cipher.doFinal(data.toString().toByteArray(Charsets.UTF_8))
            context.getSharedPreferences(alias, Context.MODE_PRIVATE).edit()
                .putString("session", android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)).commit()
        }.getOrDefault(false)
    fun load(context: Context): StaffSession? = runCatching {
        val encoded = context.getSharedPreferences(alias, Context.MODE_PRIVATE).getString("session", null) ?: return null
        val bytes = android.util.Base64.decode(encoded, android.util.Base64.NO_WRAP)
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.DECRYPT_MODE, key(), javax.crypto.spec.GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        val json = JSONObject(String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8))
        StaffSession(json.getString("token"), json.getString("username"), json.getString("role"))
    }.getOrNull()
    fun clear(context: Context) {
        context.getSharedPreferences(alias, Context.MODE_PRIVATE).edit().remove("session").apply()
    }
}

private data class StaffRequestRow(val id: String, val username: String, val telegramUsername: String?)
private data class StaffMemberRow(val id: String, val username: String, val role: String, val active: Boolean)
private data class ConanAdminItem(val id: String, val slug: String, val title: String, val status: String)
private data class ConanAdminEntry(val id: String, val entryType: String, val season: Int?, val number: Int?, val title: String, val status: String, val legacyBotLink: String? = null, val externalPlaybackUrl: String? = null)
private data class UploadRequestRow(val id: String, val entryId: String, val title: String, val status: String, val telegramApproved: Boolean, val receivedCount: Int, val catalogItemId: String = "", val contentType: String = "")
private data class UploadRequestDetail(val id: String, val entryId: String, val title: String, val status: String, val expectedQualities: List<String>, val receivedQualities: List<String>, val readyQualities: List<String>, val telegramApproved: Boolean, val catalogItemId: String = "", val contentType: String = "")

class StaffManagementActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ownerToken = intent.getStringExtra("owner_token")
        val ownerName = intent.getStringExtra("owner_name")
        setContent { MaterialTheme { StaffManagementScreen(onClose = { finish() },
            initialOwnerToken = ownerToken, initialOwnerName = ownerName) } }
    }
}

private class StaffApi {
    private val http = OkHttpClient()
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val base = BuildConfig.TELECONNECT_API_BASE_URL.trimEnd('/')
    suspend fun call(path: String, method: String = "GET", token: String? = null, body: JSONObject? = null): JSONObject =
        withContext(Dispatchers.IO) {
            require(base.startsWith("https://")) { "خادم الإدارة غير مربوط في إعدادات التطبيق." }
            val builder = Request.Builder().url(base + path).header("Accept", "application/json")
            if (token != null) builder.header("Authorization", "Bearer $token")
            when (method) {
                "POST" -> builder.post((body ?: JSONObject()).toString().toRequestBody(jsonType))
                "PATCH" -> builder.patch((body ?: JSONObject()).toString().toRequestBody(jsonType))
                else -> builder.get()
            }
            http.newCall(builder.build()).execute().use { response ->
                val text = response.body?.string().orEmpty()
                val data = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
                if (!response.isSuccessful) {
                    val code = data.optString("error")
                    val serverMessage = data.optString("message").takeIf { it.isNotBlank() && it != "null" }
                    val message = when (code) {
                        "invalid_credentials" -> "اسم المستخدم أو كلمة المرور غير صحيحة."
                        "password_reset_not_allowed_or_invalid" -> "لا يمكن تغيير كلمة المرور بهذه القيمة أو بهذه الصلاحية."
                        "unauthorized" -> "انتهت الجلسة. سجّل الدخول مجددًا."
                        "forbidden" -> "حسابك لا يملك صلاحية هذا الإجراء."
                        "too_many_attempts" -> "محاولات كثيرة. انتظر قليلًا."
                        "request_not_pending" -> "الطلب لم يعد معلّقًا."
                        "invalid_role" -> "الدور المختار غير مسموح."
                        "manager_already_assigned" -> "تم تعيين المدير بالفعل. لا يمكن إضافة مدير ثانٍ."
                        "telegram_bot_not_configured" -> "توكن البوت غير مضاف في Cloudflare Secrets."
                        "telegram_webhook_configuration_missing" -> "أضف عنوان Webhook وسر Webhook في إعدادات Worker."
                        "telegram_api_unavailable" -> "تعذر الوصول إلى Telegram Bot API. راجع حالة البوت والتوكن."
                        "telegram_webhook_registration_failed" -> "فشل تسجيل Webhook لدى Telegram. راجع العنوان والسر."
                        else -> serverMessage ?: "تعذر تنفيذ الطلب (\$code)."
                    }
                    error(message)
                }
                data
            }
        }
}

@Composable
private fun StaffManagementScreen(onClose: () -> Unit, initialOwnerToken: String?, initialOwnerName: String?) {
    val api = remember { StaffApi() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var session by remember { mutableStateOf<StaffSession?>(initialOwnerToken?.let { StaffSession(it, initialOwnerName.orEmpty(), "owner") } ?: StaffSessionStore.load(context)) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var requestMode by remember { mutableStateOf(false) }
    var telegramChallengeToken by remember { mutableStateOf("") }
    var telegramChallengeLink by remember { mutableStateOf("") }
    var telegramVerified by remember { mutableStateOf(false) }
    var telegramUsername by remember { mutableStateOf("") }
    var challengeBusy by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var requests by remember { mutableStateOf(emptyList<StaffRequestRow>()) }
    var members by remember { mutableStateOf(emptyList<StaffMemberRow>()) }
    var chosenRoles by remember { mutableStateOf(mapOf<String, String>()) }
    var seriesItems by remember { mutableStateOf(emptyList<ConanAdminItem>()) }
    var episodeEntries by remember { mutableStateOf(emptyList<ConanAdminEntry>()) }
    var selectedSeriesId by remember { mutableStateOf("") }
    var selectedEpisodeId by remember { mutableStateOf("") }
    var seriesMenu by remember { mutableStateOf(false) }
    var episodeMenu by remember { mutableStateOf(false) }
    var episodeSearch by remember { mutableStateOf("") }
    var seasonInput by remember { mutableStateOf("1") }
    var episodeInput by remember { mutableStateOf("") }
    var episodeTitle by remember { mutableStateOf("") }
    var uploadNotes by remember { mutableStateOf("") }
    var selectedQualities by remember { mutableStateOf(setOf("1080p", "720p", "480p")) }
    var publishingBusy by remember { mutableStateOf(false) }
    var publishingMessage by remember { mutableStateOf("") }
    var legacyCutoff by remember { mutableStateOf("1122") }
    var legacyBotLink by remember { mutableStateOf("") }
    var externalPlaybackUrl by remember { mutableStateOf("") }
    var legacyEpisodeNumberLookup by remember { mutableStateOf("") }
    var routingMessage by remember { mutableStateOf("") }
    var routingBusy by remember { mutableStateOf(false) }
    var showRoutingSettings by remember { mutableStateOf(false) }
    var showBotSettings by remember { mutableStateOf(false) }
    var showContentEditor by remember { mutableStateOf(false) }
    var showUploadQueue by remember { mutableStateOf(true) }
    var uploadRequests by remember { mutableStateOf(emptyList<UploadRequestRow>()) }
    var selectedUploadRequest by remember { mutableStateOf<UploadRequestDetail?>(null) }
    var uploadQueueBusy by remember { mutableStateOf(false) }
    var uploadQueueMessage by remember { mutableStateOf("") }
    var generalType by remember { mutableStateOf("movie") }
    var generalSlug by remember { mutableStateOf("") }
    var generalTitle by remember { mutableStateOf("") }
    var generalSynopsis by remember { mutableStateOf("") }
    var generalEntryNumber by remember { mutableStateOf("1") }
    var generalEntryTitle by remember { mutableStateOf("") }
    var generalBusy by remember { mutableStateOf(false) }
    var generalMessage by remember { mutableStateOf("") }

    var botStatus by remember { mutableStateOf("لم يتم فحص اتصال البوت بعد.") }
    var botLink by remember { mutableStateOf("") }
    var channelInviteLink by remember { mutableStateOf("") }
    var botBusy by remember { mutableStateOf(false) }
    var botActivationAttempted by remember { mutableStateOf(false) }

    fun loadEpisodeEntries(current: StaffSession, seriesId: String) {
        scope.launch {
            publishingBusy = true
            try {
                val result = JSONArray()
                var offset = 0
                do {
                    val page = api.call("/v1/admin/catalog/items/$seriesId/entries?offset=$offset", token = current.token)
                    val rows = page.optJSONArray("items") ?: JSONArray()
                    for (i in 0 until rows.length()) result.put(rows.optJSONObject(i))
                    offset = if (page.isNull("next_offset")) -1 else page.optInt("next_offset", -1)
                } while (offset >= 0 && offset <= 1000000)
                val next = api.call("/v1/admin/catalog/items/$seriesId/entries?next_number=1", token = current.token)
                    .optInt("next_number", 1)
                if (episodeInput.isBlank()) {
                    episodeInput = next.toString()
                    episodeTitle = "الحلقة $next"
                }
                episodeEntries = (0 until result.length()).mapNotNull { i ->
                    result.optJSONObject(i)?.let { row ->
                        ConanAdminEntry(
                            row.optString("id"), row.optString("entry_type"),
                            row.optInt("season_number", -1).takeIf { it >= 0 },
                            row.optInt("entry_number", -1).takeIf { it >= 0 },
                            row.optString("title"), row.optString("status"),
                            row.optString("legacy_bot_link").takeIf { it.startsWith("https://t.me/") || it.startsWith("https://telegram.me/") },
                            row.optString("external_playback_url").takeIf { it.startsWith("https://") }
                        )
                    }
                }.filter { it.entryType == "episode" }
                if (episodeEntries.none { it.id == selectedEpisodeId }) selectedEpisodeId = ""
            } catch (e: Exception) {
                publishingMessage = e.message ?: "تعذر تحميل حلقات كونان."
            } finally { publishingBusy = false }
        }
    }

    fun loadSeriesCatalog(current: StaffSession) {
        scope.launch {
            publishingBusy = true
            try {
                val result = api.call("/v1/admin/catalog/items?type=series", token = current.token)
                    .optJSONArray("items") ?: JSONArray()
                seriesItems = (0 until result.length()).mapNotNull { i ->
                    result.optJSONObject(i)?.let {
                        ConanAdminItem(it.optString("id"), it.optString("slug"), it.optString("title"), it.optString("status"))
                    }
                }.filter { it.slug == "detective-conan" }
                if (seriesItems.none { it.id == selectedSeriesId }) {
                    selectedSeriesId = seriesItems.firstOrNull()?.id.orEmpty()
                    selectedEpisodeId = ""
                }
                if (selectedSeriesId.isNotBlank()) loadEpisodeEntries(current, selectedSeriesId)
                else publishingMessage = "لا يوجد مسلسل في الفهرس بعد. أنشئ سجل المحقق كونان أولًا."
            } catch (e: Exception) {
                publishingMessage = e.message ?: "تعذر تحميل فهرس كونان."
            } finally { publishingBusy = false }
        }
    }

    fun seedEpisodeSlots(current: StaffSession) {
        if (publishingBusy || selectedSeriesId.isBlank()) return
        scope.launch {
            publishingBusy = true
            try {
                val result = api.call("/v1/admin/catalog/items/$selectedSeriesId/seed-slots", "POST", current.token, JSONObject())
                publishingMessage = "تم تجهيز خانات الحلقات حتى 1225. خانات جديدة: ${result.optInt("created_entries", 0)}"
                episodeInput = ""
                loadEpisodeEntries(current, selectedSeriesId)
            } catch (e: Exception) {
                publishingMessage = e.message ?: "تعذر تجهيز خانات الحلقات."
            } finally { publishingBusy = false }
        }
    }

    fun createConanSeries(current: StaffSession) {
        if (publishingBusy) return
        scope.launch {
            publishingBusy = true
            try {
                api.call("/v1/admin/catalog/items", "POST", current.token, JSONObject()
                    .put("content_type", "series")
                    .put("slug", "detective-conan")
                    .put("title", "المحقق كونان")
                    .put("synopsis", "فهرس حلقات وأعمال المحقق كونان"))
                publishingMessage = "تم إنشاء فهرس المحقق كونان كمسودة."
                loadSeriesCatalog(current)
            } catch (e: Exception) {
                publishingMessage = e.message ?: "تعذر إنشاء فهرس كونان. قد يكون موجودًا بالفعل؛ حدّث القائمة."
            } finally { publishingBusy = false }
        }
    }

    fun loadUploadRequests(current: StaffSession) {
        scope.launch {
            uploadQueueBusy = true
            try {
                val rows = api.call("/v1/admin/upload-requests", token = current.token)
                    .optJSONArray("items") ?: JSONArray()
                uploadRequests = (0 until rows.length()).mapNotNull { index ->
                    rows.optJSONObject(index)?.let { row ->
                        UploadRequestRow(
                            row.optString("id"),
                            row.optString("catalog_entry_id"),
                            row.optString("entry_title").takeIf { it.isNotBlank() && it != "null" } ?: row.optString("item_title"),
                            row.optString("status"),
                            row.optInt("telegram_approved") == 1 || row.optBoolean("telegram_approved"),
                            row.optInt("received_media_count"),
                            row.optString("catalog_item_id"),
                            row.optString("content_type")
                        )
                    }
                }
            } catch (e: Exception) {
                uploadQueueMessage = e.message ?: "تعذر تحميل طلبات الرفع."
            } finally { uploadQueueBusy = false }
        }
    }

    fun createEpisodeAndRequestUpload(current: StaffSession) {
        if (publishingBusy) return
        val season = seasonInput.toIntOrNull()
        val number = episodeInput.toIntOrNull()
        if (selectedSeriesId.isBlank() || season == null || season < 0 || number == null || number < 1 ||
            episodeTitle.isBlank() || selectedQualities.isEmpty()) {
            publishingMessage = "راجع الموسم ورقم الحلقة والعنوان واختر جودة واحدة على الأقل."
            return
        }
        scope.launch {
            publishingBusy = true
            try {
                val created = api.call(
                    "/v1/admin/catalog/items/$selectedSeriesId/entries", "POST", current.token,
                    JSONObject().put("entry_type", "episode").put("season_number", season)
                        .put("entry_number", number).put("title", episodeTitle.trim())
                )
                val entryId = created.getString("id")
                api.call("/v1/admin/upload-requests", "POST", current.token, JSONObject()
                    .put("catalog_item_id", selectedSeriesId)
                    .put("catalog_entry_id", entryId)
                    .put("expected_qualities", JSONArray(selectedQualities.sorted()))
                    .put("notes", uploadNotes.trim()))
                selectedEpisodeId = entryId
                publishingMessage = "تم إنشاء الحلقة وإرسال طلب رفعها إلى بوت تيليجرام. ارفع الملفات ردًا على رسالة الطلب في قناة التخزين."
                loadUploadRequests(current)
                episodeInput = ""
                episodeTitle = ""
                uploadNotes = ""
                loadEpisodeEntries(current, selectedSeriesId)
            } catch (e: Exception) {
                publishingMessage = e.message ?: "تعذر إنشاء الحلقة أو إرسال طلب الرفع."
            } finally { publishingBusy = false }
        }
    }

    fun requestExistingEpisodeUpload(current: StaffSession) {
        if (publishingBusy) return
        val entry = episodeEntries.firstOrNull { it.id == selectedEpisodeId }
        if (selectedSeriesId.isBlank() || entry == null || selectedQualities.isEmpty()) {
            publishingMessage = "اختر حلقة موجودة وجودة واحدة على الأقل."
            return
        }
        scope.launch {
            publishingBusy = true
            try {
                api.call("/v1/admin/upload-requests", "POST", current.token, JSONObject()
                    .put("catalog_item_id", selectedSeriesId)
                    .put("catalog_entry_id", entry.id)
                    .put("expected_qualities", JSONArray(selectedQualities.sorted()))
                    .put("notes", uploadNotes.trim()))
                publishingMessage = "تم إرسال طلب رفع الحلقة إلى بوت تيليجرام. ارفع الملفات ردًا على رسالة الطلب في قناة التخزين."
                loadUploadRequests(current)
                uploadNotes = ""
            } catch (e: Exception) {
                publishingMessage = e.message ?: "تعذر إرسال طلب رفع الحلقة."
            } finally { publishingBusy = false }
        }
    }

    fun createGeneralContent(current: StaffSession) {
        if (generalBusy) return
        val type = generalType
        val slug = generalSlug.trim().lowercase()
        val title = generalTitle.trim()
        val entryNumber = generalEntryNumber.toIntOrNull()
        if (slug.isBlank() || !slug.matches(Regex("[a-z0-9]+(?:-[a-z0-9]+)*")) || title.isBlank()) {
            generalMessage = "اكتب عنوانًا ورابطًا مختصرًا بالإنجليزية مثل: my-movie."
            return
        }
        if (type == "manga" && (entryNumber == null || entryNumber < 1 || generalEntryTitle.isBlank())) {
            generalMessage = "اكتب رقم الفصل وعنوانه."
            return
        }
        if (type in setOf("movie", "manga") && selectedQualities.isEmpty()) {
            generalMessage = "اختر جودة واحدة على الأقل."
            return
        }
        scope.launch {
            generalBusy = true
            try {
                val created = api.call("/v1/admin/catalog/items", "POST", current.token,
                    JSONObject().put("content_type", type).put("slug", slug).put("title", title)
                        .put("synopsis", generalSynopsis.trim()))
                val itemId = created.getString("id")
                if (type == "news") {
                    api.call("/v1/admin/catalog/items/$itemId/publish", "POST", current.token)
                    generalMessage = "تم نشر الخبر وأصبح متاحًا للمشاهدين."
                } else if (type == "movie") {
                    api.call("/v1/admin/upload-requests", "POST", current.token,
                        JSONObject().put("catalog_item_id", itemId)
                            .put("expected_qualities", JSONArray(selectedQualities.sorted())))
                    generalMessage = "تم إنشاء الفيلم وإرسال طلب رفع ملفه إلى البوت."
                    loadUploadRequests(current)
                } else {
                    val entry = api.call("/v1/admin/catalog/items/" + itemId + "/entries", "POST", current.token,
                        JSONObject().put("entry_type", "chapter").put("entry_number", entryNumber)
                            .put("title", generalEntryTitle.trim()))
                    api.call("/v1/admin/upload-requests", "POST", current.token,
                        JSONObject().put("catalog_item_id", itemId).put("catalog_entry_id", entry.getString("id"))
                            .put("expected_qualities", JSONArray(selectedQualities.sorted())))
                    generalMessage = "تم إنشاء المانجا والفصل الأول وإرسال طلب رفعه للبوت."
                    loadUploadRequests(current)
                }
                generalSlug = ""
                generalTitle = ""
                generalSynopsis = ""
                generalEntryNumber = "1"
                generalEntryTitle = ""
            } catch (e: Exception) {
                generalMessage = e.message ?: "تعذر إضافة المحتوى."
            } finally { generalBusy = false }
        }
    }

    fun checkBot(current: StaffSession) {
        if (botBusy) return
        scope.launch {
            botBusy = true
            try {
                val state = api.call("/v1/admin/telegram/status", token = current.token)
                val connected = state.optBoolean("url_configured")
                val matches = state.optBoolean("webhook_matches_expected_url")
                val channelConfigured = state.optBoolean("owner_channel_configured")
                val botIsAdmin = state.optBoolean("bot_is_channel_admin")
                val ownerTelegramId = state.optString("owner_telegram_id").takeIf { it.isNotBlank() && it != "null" }
                val storageChatId = state.optString("storage_chat_id").takeIf { it.isNotBlank() && it != "null" }
                val pending = state.optInt("pending_update_count", 0)
                val lastError = state.optString("last_error_message").takeIf { it.isNotBlank() && it != "null" }
                channelInviteLink = state.optString("owner_storage_invite_link").takeIf { it.startsWith("https://t.me/") }.orEmpty()
                val setup = api.call("/v1/setup/status")
                val botUsername = setup.optString("telegram_bot_username").removePrefix("@")
                botLink = botUsername.takeIf { it.isNotBlank() && it != "null" }?.let { "https://t.me/$it" }.orEmpty()
                botStatus = buildString {
                    append(when {
                        matches -> "Webhook البوت متصل بعنوان Worker الصحيح."
                        connected -> "Webhook مسجل، لكنه يشير إلى عنوان Worker مختلف. اضغط تصحيح الربط."
                        else -> "البوت لم يسجل Webhook حتى الآن."
                    })
                    append("\\nحالة قناة المالك: ")
                    append(if (channelConfigured) "تم إنشاء قناة التخزين." else "لم يتم تأسيس قناة التخزين بعد.")
                    if (ownerTelegramId != null) append("\\nحساب Telegram المالك: $ownerTelegramId")
                    if (storageChatId != null) append("\\nقناة التخزين: $storageChatId")
                    if (channelConfigured) append("\\nصلاحية البوت في القناة: ${if (botIsAdmin) "مشرف" else "غير متأكد / ليس مشرفًا"}")
                    append("\\nالتحديثات المعلقة: $pending")
                    if (lastError != null) append("\\nآخر خطأ من Telegram: $lastError")
                }
            } catch (e: Exception) {
                botStatus = e.message ?: "تعذر فحص اتصال البوت."
            } finally {
                botBusy = false
            }
        }
    }

    fun registerBot(current: StaffSession) {
        if (botBusy) return
        scope.launch {
            botBusy = true
            try {
                api.call("/v1/admin/telegram/webhook/register", "POST", current.token, JSONObject())
                val state = api.call("/v1/admin/telegram/status", token = current.token)
                channelInviteLink = state.optString("owner_storage_invite_link").takeIf { it.startsWith("https://t.me/") }.orEmpty()
                val setup = api.call("/v1/setup/status")
                val botUsername = setup.optString("telegram_bot_username").removePrefix("@")
                botLink = botUsername.takeIf { it.isNotBlank() && it != "null" }?.let { "https://t.me/$it" }.orEmpty()
                botStatus = buildString {
                    append(when {
                        state.optBoolean("webhook_matches_expected_url") ->
                            "تم تسجيل Webhook والتحقق من عنوان Worker الصحيح."
                        state.optBoolean("url_configured") ->
                            "Telegram ما زال يشير إلى عنوان مختلف. أعد الفحص أو راجع إعدادات Worker."
                        else -> "تم إرسال طلب التسجيل، لكن Telegram لم يؤكد وجود Webhook بعد."
                    })
                    if (state.optBoolean("owner_channel_configured")) {
                        append("\\nقناة التخزين: ${state.optString("storage_chat_id")}")
                        append("\\nصلاحية البوت: ${if (state.optBoolean("bot_is_channel_admin")) "مشرف" else "غير متأكد / ليس مشرفًا"}")
                    } else {
                        append("\\nلم يتم تأسيس قناة المالك بعد.")
                    }
                    append("\\nالتحديثات المعلقة: ${state.optInt("pending_update_count", 0)}")
                }
            } catch (e: Exception) {
                botStatus = e.message ?: "تعذر تسجيل Webhook البوت."
            } finally {
                botBusy = false
            }
        }
    }

    fun loadDashboard(current: StaffSession) {
        scope.launch {
            busy = true
            try {
                if (current.role == "owner" || current.role == "administrator") {
                    val pending = api.call("/v1/admin/staff-requests", token = current.token)
                        .optJSONArray("items") ?: JSONArray()
                    requests = (0 until pending.length()).mapNotNull { i ->
                        pending.optJSONObject(i)?.let {
                            StaffRequestRow(
                                it.optString("id"),
                                it.optString("username"),
                                it.optString("telegram_username").takeIf { name -> name.isNotBlank() && name != "null" }
                            )
                        }
                    }
                    val list = api.call("/v1/admin/staff", token = current.token).optJSONArray("items") ?: JSONArray()
                    members = (0 until list.length()).mapNotNull { i ->
                        list.optJSONObject(i)?.let {
                            StaffMemberRow(it.optString("id"), it.optString("username"), it.optString("role"),
                                it.optInt("active") == 1 || it.optBoolean("active"))
                        }
                    }
                } else {
                    requests = emptyList()
                    members = emptyList()
                }
                if (current.role in setOf("owner", "administrator", "editor")) {
                    loadSeriesCatalog(current)
                }
                message = ""
            } catch (e: Exception) { message = e.message ?: "تعذر تحميل لوحة الإدارة." }
            finally { busy = false }
        }
    }

    fun createTelegramChallenge() {
        if (challengeBusy) return
        scope.launch {
            challengeBusy = true
            telegramVerified = false
            telegramChallengeToken = ""
            telegramChallengeLink = ""
            try {
                val result = api.call("/v1/staff-requests/telegram-challenge", "POST")
                telegramChallengeToken = result.getString("challenge_token")
                telegramChallengeLink = result.getString("bot_link")
                message = "افتح رابط البوت واضغط Start، ثم ارجع واضغط التحقق."
            } catch (e: Exception) {
                message = e.message ?: "تعذر إنشاء رابط تحقق Telegram."
            } finally { challengeBusy = false }
        }
    }

    fun verifyTelegramChallenge() {
        val token = telegramChallengeToken
        if (token.isBlank() || challengeBusy) return
        scope.launch {
            challengeBusy = true
            try {
                val result = api.call("/v1/staff-requests/telegram-challenge/$token")
                telegramVerified = result.optBoolean("verified")
                telegramUsername = result.optString("telegram_username").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
                message = if (telegramVerified) {
                    "تم إثبات حساب Telegram ${if (telegramUsername.isNotBlank()) "@$telegramUsername" else "الخاص بك"} بنجاح."
                } else {
                    when (result.optString("status")) {
                        "expired" -> "انتهت صلاحية الرابط. أنشئ رابط تحقق جديدًا."
                        else -> "لم يصل تأكيد Telegram بعد. افتح رابط البوت واضغط Start ثم أعد التحقق."
                    }
                }
            } catch (e: Exception) {
                message = e.message ?: "تعذر فحص إثبات Telegram."
            } finally { challengeBusy = false }
        }
    }

    fun loadRouting(current: StaffSession) {
        scope.launch {
            routingBusy = true
            try {
                val result = api.call("/v1/admin/catalog/routing", token = current.token)
                legacyCutoff = result.optInt("legacy_cutoff", 1122).toString()
            } catch (e: Exception) {
                routingMessage = e.message ?: "تعذر تحميل إعدادات توجيه الحلقات."
            } finally { routingBusy = false }
        }
    }

    fun submitAuth() {
        if (busy) return
        scope.launch {
            busy = true; message = ""
            try {
                if (requestMode) {
                    check(telegramVerified && telegramChallengeToken.isNotBlank()) {
                        "لازم تثبت حساب Telegram الأول."
                    }
                    api.call("/v1/staff-requests", "POST", body = JSONObject()
                        .put("username", username.trim())
                        .put("password", password)
                        .put("telegram_challenge_token", telegramChallengeToken))
                    password = ""
                    telegramChallengeToken = ""
                    telegramChallengeLink = ""
                    telegramVerified = false
                    message = "طلبك اتبعت للمالك بعد التحقق من حساب Telegram. الدخول متاح بعد الموافقة."
                } else {
                    val result = api.call("/v1/auth/login", "POST", body = JSONObject()
                        .put("username", username.trim()).put("password", password))
                    val user = result.optJSONObject("user") ?: JSONObject()
                    val current = StaffSession(result.getString("token"), user.optString("username"), user.optString("role"))
                    session = current
                    val saved = StaffSessionStore.save(context, current)
                    password = ""
                    if (!saved || StaffSessionStore.load(context)?.token != current.token) {
                        message = "تم تسجيل الدخول، لكن تعذر حفظ الجلسة على هذا الجهاز. قد تحتاج لتسجيل الدخول مرة أخرى."
                    }
                    // Dashboard data is loaded by the session-keyed effect.
                }
            } catch (e: Exception) { message = e.message ?: "تعذر إكمال العملية." }
            finally { busy = false }
        }
    }

    fun loadUploadRequestDetail(current: StaffSession, row: UploadRequestRow) {
        scope.launch {
            uploadQueueBusy = true
            try {
                val result = api.call("/v1/admin/upload-requests/${row.id}", token = current.token)
                val request = result.optJSONObject("request") ?: JSONObject()
                val expectedJson = runCatching { JSONArray(request.optString("expected_qualities_json", "[]")) }.getOrDefault(JSONArray())
                val expected = (0 until expectedJson.length()).mapNotNull { expectedJson.optString(it).takeIf(String::isNotBlank) }
                val media = result.optJSONArray("media") ?: JSONArray()
                val received = (0 until media.length()).mapNotNull { media.optJSONObject(it)?.optString("quality_label")?.takeIf(String::isNotBlank) }
                val ready = (0 until media.length()).mapNotNull { index ->
                    media.optJSONObject(index)?.takeIf { mediaRow ->
                        mediaRow.optString("status") in setOf("ready", "imported") &&
                            mediaRow.optString("ingestion_status") == "imported"
                    }?.optString("quality_label")?.takeIf(String::isNotBlank)
                }
                selectedUploadRequest = UploadRequestDetail(
                    request.optString("id", row.id),
                    request.optString("catalog_entry_id", row.entryId),
                    request.optString("entry_title", row.title),
                    request.optString("status", row.status),
                    expected,
                    received,
                    ready,
                    request.optInt("telegram_approved") == 1 || request.optBoolean("telegram_approved", row.telegramApproved),
                    request.optString("catalog_item_id", row.catalogItemId),
                    request.optString("content_type", row.contentType)
                )
                uploadQueueMessage = "تم تحديث تفاصيل طلب الرفع."
            } catch (e: Exception) {
                uploadQueueMessage = e.message ?: "تعذر تحميل تفاصيل طلب الرفع."
            } finally { uploadQueueBusy = false }
        }
    }

    fun publishEpisodeFromRequest(current: StaffSession) {
        val detail = selectedUploadRequest ?: return
        val complete = detail.expectedQualities.isNotEmpty() &&
            detail.expectedQualities.all { it in detail.readyQualities }
        val standaloneMovie = detail.contentType == "movie"
        if (!detail.telegramApproved || !complete || (!standaloneMovie && detail.entryId.isBlank()) || (standaloneMovie && detail.catalogItemId.isBlank())) {
            uploadQueueMessage = "لا يمكن النشر قبل اعتماد البوت واكتمال فهرسة كل الجودات المطلوبة. الملفات المستلمة وحدها لا تكفي."
            return
        }
        scope.launch {
            uploadQueueBusy = true
            try {
                if (standaloneMovie) {
                    api.call("/v1/admin/catalog/items/" + detail.catalogItemId + "/publish", "POST", current.token)
                } else {
                    api.call("/v1/admin/catalog/entries/" + detail.entryId + "/publish", "POST", current.token)
                }
                uploadQueueMessage = "تم نشر المحتوى " + detail.title + " في فهرس المشاهدة."
                selectedUploadRequest = null
                loadUploadRequests(current)
                if (selectedSeriesId.isNotBlank()) loadEpisodeEntries(current, selectedSeriesId)
            } catch (e: Exception) {
                uploadQueueMessage = e.message ?: "تعذر نشر الحلقة."
            } finally { uploadQueueBusy = false }
        }
    }

    fun loadLegacyEpisodeByNumber(current: StaffSession) {
        val number = legacyEpisodeNumberLookup.toIntOrNull()
        if (number == null || number !in 1..20000 || selectedSeriesId.isBlank()) {
            routingMessage = "اكتب رقم حلقة صحيحًا واختر فهرس كونان."
            return
        }
        scope.launch {
            routingBusy = true
            try {
                val result = api.call(
                    "/v1/admin/catalog/items/$selectedSeriesId/entries?episode_number=$number",
                    token = current.token
                ).optJSONArray("items") ?: JSONArray()
                val found = (0 until result.length()).mapNotNull { index ->
                    result.optJSONObject(index)?.let { row ->
                        ConanAdminEntry(
                            row.optString("id"), row.optString("entry_type"),
                            row.optInt("season_number", -1).takeIf { it >= 0 },
                            row.optInt("entry_number", -1).takeIf { it >= 0 },
                            row.optString("title"), row.optString("status"),
                            row.optString("legacy_bot_link").takeIf { it.startsWith("https://t.me/") || it.startsWith("https://telegram.me/") },
                            row.optString("external_playback_url").takeIf { it.startsWith("https://") }
                        )
                    }
                }.firstOrNull { it.entryType == "episode" && it.number == number }
                if (found == null) {
                    routingMessage = "الحلقة $number غير موجودة في الفهرس. أنشئها أولًا."
                } else {
                    episodeEntries = (episodeEntries.filterNot { it.id == found.id } + found)
                    selectedEpisodeId = found.id
                    legacyBotLink = found.legacyBotLink.orEmpty()
                    externalPlaybackUrl = found.externalPlaybackUrl.orEmpty()
                    routingMessage = "تم تحميل الحلقة $number لإدارة رابطها."
                }
            } catch (e: Exception) {
                routingMessage = e.message ?: "تعذر البحث عن الحلقة."
            } finally { routingBusy = false }
        }
    }

    fun bootstrapLegacyEpisodes(current: StaffSession) {
        scope.launch {
            routingBusy = true
            try {
                val result = api.call(
                    "/v1/admin/catalog/conan/legacy-episodes/bootstrap",
                    "POST",
                    current.token
                )
                val created = result.optInt("created_entries", 0)
                val cutoff = result.optInt("legacy_cutoff", legacyCutoff.toIntOrNull() ?: 1122)
                routingMessage = "تم تجهيز خانات الحلقات حتى $cutoff. خانات جديدة: $created."
                if (selectedSeriesId.isNotBlank()) loadEpisodeEntries(current, selectedSeriesId)
            } catch (e: Exception) {
                routingMessage = e.message ?: "تعذر تجهيز خانات الحلقات القديمة."
            } finally { routingBusy = false }
        }
    }

    fun saveLegacyCutoff(current: StaffSession) {
        val cutoff = legacyCutoff.toIntOrNull()
        if (cutoff == null || cutoff !in 0..20000) {
            routingMessage = "اكتب رقمًا صحيحًا من 0 إلى 20000."
            return
        }
        scope.launch {
            routingBusy = true
            try {
                api.call("/v1/admin/catalog/routing", "PATCH", current.token, JSONObject().put("legacy_cutoff", cutoff))
                routingMessage = "تم حفظ حد التوجيه: الحلقات حتى $cutoff عبر البوت."
            } catch (e: Exception) {
                routingMessage = e.message ?: "تعذر حفظ حد التوجيه."
            } finally { routingBusy = false }
        }
    }

    fun saveLegacyLink(current: StaffSession) {
        val entryId = selectedEpisodeId
        if (entryId.isBlank()) {
            routingMessage = "اختَر الحلقة أولًا."
            return
        }
        scope.launch {
            routingBusy = true
            try {
                val link = legacyBotLink.trim()
                api.call(
                    "/v1/admin/catalog/entries/$entryId/legacy-link",
                    "PATCH",
                    current.token,
                    JSONObject().put("legacy_bot_link", if (link.isBlank()) JSONObject.NULL else link)
                )
                episodeEntries = episodeEntries.map { if (it.id == entryId) it.copy(legacyBotLink = if (link.isBlank()) null else link) else it }
                routingMessage = if (link.isBlank()) "تم حذف رابط الحلقة." else "تم حفظ رابط الحلقة."
            } catch (e: Exception) {
                routingMessage = e.message ?: "تعذر حفظ رابط الحلقة."
            } finally { routingBusy = false }
        }
    }

    fun saveExternalPlaybackSource(current: StaffSession) {
        val entryId = selectedEpisodeId
        if (entryId.isBlank()) {
            routingMessage = "اختَر الحلقة أولًا."
            return
        }
        scope.launch {
            routingBusy = true
            try {
                val source = externalPlaybackUrl.trim()
                api.call(
                    "/v1/admin/catalog/entries/$entryId/video-source",
                    "PATCH",
                    current.token,
                    JSONObject().put("external_playback_url", if (source.isBlank()) JSONObject.NULL else source)
                )
                episodeEntries = episodeEntries.map {
                    if (it.id == entryId) it.copy(externalPlaybackUrl = if (source.isBlank()) null else source) else it
                }
                routingMessage = if (source.isBlank()) "تم حذف مصدر الفيديو الخارجي." else "تم حفظ مصدر الفيديو الخارجي."
            } catch (e: Exception) {
                routingMessage = e.message ?: "تعذر حفظ مصدر الفيديو الخارجي."
            } finally { routingBusy = false }
        }
    }

    fun decide(row: StaffRequestRow, approve: Boolean) {
        val current = session ?: return
        val role = chosenRoles[row.id] ?: "editor"
        scope.launch {
            busy = true
            try {
                api.call("/v1/admin/staff-requests/${row.id}/decision", "POST", current.token,
                    JSONObject().put("approve", approve).put("role", role))
                message = if (approve) "تم اعتماد ${row.username}." else "تم رفض الطلب."
                loadDashboard(current)
            } catch (e: Exception) { message = e.message ?: "تعذر تحديث الطلب." }
            finally { busy = false }
        }
    }

    fun promoteToManager(member: StaffMemberRow) {
        val current = session ?: return
        if (current.role != "owner" || member.role == "owner" || member.role == "administrator") return
        scope.launch {
            busy = true
            try {
                api.call("/v1/admin/staff/${member.id}", "PATCH", current.token, JSONObject().put("role", "administrator"))
                message = "تمت ترقية ${member.username} إلى مدير."
                loadDashboard(current)
            } catch (e: Exception) { message = e.message ?: "تعذرت ترقية المشرف." }
            finally { busy = false }
        }
    }

    fun resetStaffPassword(current: StaffSession, member: StaffMemberRow, newPassword: String) {
        if (current.role != "owner") return
        if (newPassword.length !in 12..128) {
            message = "كلمة المرور الجديدة لازم تكون من 12 إلى 128 حرفًا."
            return
        }
        scope.launch {
            busy = true
            try {
                api.call("/v1/admin/staff/" + member.id, "PATCH", current.token,
                    JSONObject().put("password", newPassword))
                if (member.role == "owner" && member.username == current.username) {
                    StaffSessionStore.clear(context)
                    session = null
                    username = member.username
                    message = "تم تغيير كلمة مرور المالك. سجّل الدخول الآن بكلمة المرور الجديدة."
                } else {
                    message = "تم تغيير كلمة مرور " + member.username + ". لازم يسجل الدخول بكلمة المرور الجديدة."
                }
            } catch (e: Exception) {
                message = e.message ?: "تعذر تغيير كلمة المرور."
            } finally { busy = false }
        }
    }

    fun setActive(member: StaffMemberRow, active: Boolean) {
        val current = session ?: return
        scope.launch {
            busy = true
            try {
                api.call("/v1/admin/staff/${member.id}", "PATCH", current.token, JSONObject().put("active", active))
                loadDashboard(current)
            } catch (e: Exception) { message = e.message ?: "تعذر تحديث الحساب." }
            finally { busy = false }
        }
    }

    // Activate the bot independently of dashboard loading, including the initial owner session.
    LaunchedEffect(session?.token) {
        val current = session
        if (current != null && current.role == "owner" && !botActivationAttempted) {
            botActivationAttempted = true
            registerBot(current)
        }
    }
    LaunchedEffect(session?.token) {
        session?.let { current ->
            // Owner bootstrap arrives through the setup activity; persist that session too.
            if (current.role == "owner" && StaffSessionStore.load(context)?.token != current.token) {
                StaffSessionStore.save(context, current)
            }
            loadDashboard(current)
            if (current.role in setOf("owner", "administrator", "editor")) {
                loadRouting(current)
                loadUploadRequests(current)
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (session == null) "دخول فريق المتحري" else "لوحة الإدارة", style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = onClose) { Text("إغلاق") }
        }
        if (session == null) {
            Text(if (requestMode) "طلب المشرف مرتبط بحساب Telegram موثّق. لن يقبل الخادم رقم Telegram مرسلًا من التطبيق دون إثبات عبر البوت." else "حساب الإدارة منفصل عن جلسة المشاهدة، ويحتاج اسم المستخدم وكلمة المرور.")
            OutlinedTextField(username, { username = it }, Modifier.fillMaxWidth(), label = { Text("اسم المستخدم") }, singleLine = true)
            OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("كلمة المرور (12 حرفًا على الأقل)") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
            if (requestMode) {
                OutlinedButton(onClick = { createTelegramChallenge() }, enabled = !challengeBusy, modifier = Modifier.fillMaxWidth()) {
                    Text(if (challengeBusy) "جارٍ تجهيز التحقق…" else "1. إنشاء رابط تحقق Telegram")
                }
                if (telegramChallengeLink.isNotBlank()) {
                    Button(onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(telegramChallengeLink)))
                        }.onFailure { message = "تعذر فتح Telegram. انسخ الرابط وافتحه يدويًا." }
                    }, modifier = Modifier.fillMaxWidth()) { Text("2. فتح البوت والضغط على Start") }
                    OutlinedButton(onClick = { verifyTelegramChallenge() }, enabled = !challengeBusy, modifier = Modifier.fillMaxWidth()) {
                        Text("3. التحقق من حساب Telegram")
                    }
                }
                if (telegramVerified) Text(
                    "تم التحقق: ${if (telegramUsername.isNotBlank()) "@$telegramUsername" else "حساب Telegram"}",
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Button(
                onClick = { submitAuth() },
                enabled = !busy && username.isNotBlank() && password.isNotBlank() && (!requestMode || telegramVerified),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (busy) "جارٍ التنفيذ…" else if (requestMode) "4. إرسال طلب المشرف" else "تسجيل الدخول")
            }
            TextButton(onClick = {
                requestMode = !requestMode
                telegramChallengeToken = ""
                telegramChallengeLink = ""
                telegramVerified = false
                telegramUsername = ""
                message = ""
            }) {
                Text(if (requestMode) "لدي حساب معتمد — تسجيل الدخول" else "طلب الانضمام لفريق الإدارة")
            }
        } else {
            val current = session!!
            Text("مرحبًا ${current.username} • ${if (current.role == "owner") "المالك" else if (current.role == "administrator") "المدير" else current.role}")
            TextButton(onClick = { StaffSessionStore.clear(context); session = null; requests = emptyList(); members = emptyList() }) { Text("تسجيل الخروج") }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (current.role in setOf("owner", "administrator", "editor")) {
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("إضافة أفلام ومانجا وأخبار", style = MaterialTheme.typography.titleMedium)
                                var generalTypeMenu by remember { mutableStateOf(false) }
                                Box {
                                    OutlinedButton(onClick = { generalTypeMenu = true }, modifier = Modifier.fillMaxWidth()) {
                                        Text(when (generalType) { "manga" -> "مانجا / فصل"; "news" -> "خبر"; else -> "فيلم" })
                                    }
                                    DropdownMenu(expanded = generalTypeMenu, onDismissRequest = { generalTypeMenu = false }) {
                                        listOf("movie" to "فيلم", "manga" to "مانجا / فصل", "news" to "خبر").forEach { option ->
                                            DropdownMenuItem(text = { Text(option.second) }, onClick = {
                                                generalType = option.first
                                                generalTypeMenu = false
                                            })
                                        }
                                    }
                                }
                                OutlinedTextField(generalTitle, { generalTitle = it }, Modifier.fillMaxWidth(), label = { Text("عنوان المحتوى") }, singleLine = true)
                                OutlinedTextField(generalSlug, { generalSlug = it.take(100) }, Modifier.fillMaxWidth(), label = { Text("الرابط المختصر بالإنجليزية") }, singleLine = true)
                                OutlinedTextField(generalSynopsis, { generalSynopsis = it.take(3000) }, Modifier.fillMaxWidth(), label = { Text("الوصف (اختياري)") }, minLines = 2)
                                if (generalType == "manga") {
                                    OutlinedTextField(generalEntryNumber, { generalEntryNumber = it.filter(Char::isDigit) }, Modifier.fillMaxWidth(), label = { Text("رقم الفصل") }, singleLine = true)
                                    OutlinedTextField(generalEntryTitle, { generalEntryTitle = it }, Modifier.fillMaxWidth(), label = { Text("عنوان الفصل") }, singleLine = true)
                                }
                                if (generalType != "news") {
                                    Text("الجودات المطلوبة", style = MaterialTheme.typography.titleSmall)
                                    listOf("1080p", "720p", "480p").forEach { quality ->
                                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                            Checkbox(checked = quality in selectedQualities, onCheckedChange = { checked ->
                                                selectedQualities = if (checked) selectedQualities + quality else selectedQualities - quality
                                            })
                                            Text(quality)
                                        }
                                    }
                                }
                                Button(onClick = { createGeneralContent(current) }, enabled = !generalBusy, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (generalBusy) "جارٍ الإضافة…" else if (generalType == "news") "إنشاء ونشر الخبر" else "إنشاء وإرسال طلب الرفع")
                                }
                                if (generalMessage.isNotBlank()) Text(generalMessage, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }

                if (current.role == "owner") {
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { showBotSettings = !showBotSettings }) { Text(if (showBotSettings) "إخفاء إعدادات البوت" else "إعدادات بوت تيليجرام") }
                                if (showBotSettings) {
                                Text("التوكن وسر Webhook يظلان داخل Cloudflare Secrets فقط؛ لا تكتبهما في التطبيق أو ترسلهما في المحادثة.", style = MaterialTheme.typography.bodySmall)
                                if (channelInviteLink.isNotBlank()) {
                                    Text("دعوة قناة التخزين (للمالك فقط):", style = MaterialTheme.typography.bodySmall)
                                    Text(channelInviteLink, style = MaterialTheme.typography.bodySmall)
                                    OutlinedButton(onClick = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(ClipData.newPlainText("Private storage invite", channelInviteLink))
                                        Toast.makeText(context, "تم نسخ رابط القناة", Toast.LENGTH_SHORT).show()
                                    }) { Text("نسخ رابط القناة الخاصة") }
                                } else {
                                    Text("رابط القناة سيظهر بعد تأسيس حساب المالك وإنشاء قناة التخزين.", style = MaterialTheme.typography.bodySmall)
                                }
                                Text(botStatus, style = MaterialTheme.typography.bodyMedium)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { checkBot(current) }, enabled = !botBusy) {
                                        Text("فحص الاتصال")
                                    }
                                    Button(onClick = { registerBot(current) }, enabled = !botBusy) {
                                        Text(if (botBusy) "جارٍ التنفيذ…" else "تسجيل / تصحيح Webhook")
                                    }
                                }
                                }
                            }
                        }
                    }
                }
                if (current.role in setOf("owner", "administrator", "editor")) {
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                TextButton(onClick = { showContentEditor = !showContentEditor }) { Text(if (showContentEditor) "إخفاء إضافة المحتوى" else "إضافة محتوى المحقق كونان") }
                                if (showContentEditor) {
                                Text("اختر فهرس كونان وحلقة موجودة، أو أنشئ حلقة جديدة. طلب الرفع يصل إلى البوت، ثم ارفع كل جودة ردًا على رسالة الطلب في قناة التخزين.", style = MaterialTheme.typography.bodySmall)
                                if (seriesItems.isEmpty()) {
                                    Text("لم يتم العثور على فهرس مسلسل.", style = MaterialTheme.typography.bodySmall)
                                    OutlinedButton(onClick = { createConanSeries(current) }, enabled = !publishingBusy) {
                                        Text("إنشاء فهرس المحقق كونان")
                                    }
                                } else {
                                    Box {
                                        OutlinedButton(onClick = { seriesMenu = true }, enabled = !publishingBusy) {
                                            Text(seriesItems.firstOrNull { it.id == selectedSeriesId }?.title ?: "اختيار المسلسل")
                                        }
                                        DropdownMenu(expanded = seriesMenu, onDismissRequest = { seriesMenu = false }) {
                                            seriesItems.forEach { item ->
                                                DropdownMenuItem(text = { Text(item.title + " • " + item.status) }, onClick = {
                                                    selectedSeriesId = item.id
                                                    selectedEpisodeId = ""
                                                    seriesMenu = false
                                                    loadEpisodeEntries(current, item.id)
                                                })
                                            }
                                        }
                                    }
                                    Box {
                                        OutlinedButton(onClick = { episodeSearch = ""; episodeMenu = true }, enabled = !publishingBusy && episodeEntries.isNotEmpty()) {
                                            Text(episodeEntries.firstOrNull { it.id == selectedEpisodeId }?.let {
                                                "الموسم ${it.season ?: 1} • الحلقة ${it.number ?: 0} — ${it.title}"
                                            } ?: "اختيار حلقة موجودة")
                                        }
                                        DropdownMenu(expanded = episodeMenu, onDismissRequest = { episodeMenu = false }) {
                                            OutlinedTextField(episodeSearch, { episodeSearch = it }, label = { Text("بحث برقم أو عنوان الحلقة") }, singleLine = true)
                                            val query = episodeSearch.trim()
                                            val matches = episodeEntries.filter { query.isEmpty() || it.number?.toString()?.contains(query) == true || it.title.contains(query, ignoreCase = true) }.take(50)
                                            if (matches.isEmpty()) DropdownMenuItem(text = { Text("لا توجد نتائج") }, onClick = {}, enabled = false)
                                            matches.forEach { entry ->
                                                DropdownMenuItem(text = {
                                                    Text("م${entry.season ?: 1} • ح${entry.number ?: 0} — ${entry.title} • ${entry.status}")
                                                }, onClick = {
                                                    selectedEpisodeId = entry.id
                                                    legacyBotLink = entry.legacyBotLink.orEmpty()
                                                    externalPlaybackUrl = entry.externalPlaybackUrl.orEmpty()
                                                    episodeMenu = false
                                                })
                                            }
                                        }
                                    }
                                    Text("أو إنشاء حلقة جديدة", style = MaterialTheme.typography.titleSmall)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(seasonInput, { seasonInput = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text("الموسم") }, singleLine = true)
                                        OutlinedTextField(episodeInput, { episodeInput = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text("رقم الحلقة") }, singleLine = true)
                                    }
                                    OutlinedTextField(episodeTitle, { episodeTitle = it }, Modifier.fillMaxWidth(), label = { Text("عنوان الحلقة الجديدة") }, singleLine = true)
                                    Text("الجودات المطلوبة", style = MaterialTheme.typography.titleSmall)
                                    listOf("1080p", "720p", "480p").forEach { quality ->
                                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                            Checkbox(checked = quality in selectedQualities, onCheckedChange = { checked ->
                                                selectedQualities = if (checked) selectedQualities + quality else selectedQualities - quality
                                            })
                                            Text(quality)
                                        }
                                    }
                                    OutlinedTextField(uploadNotes, { uploadNotes = it.take(500) }, Modifier.fillMaxWidth(), label = { Text("ملاحظات الرفع (اختياري)") })
                                    Button(onClick = { requestExistingEpisodeUpload(current) }, enabled = !publishingBusy && selectedEpisodeId.isNotBlank() && selectedQualities.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                                        Text("طلب رفع الحلقة المختارة")
                                    }
                                    Button(onClick = { createEpisodeAndRequestUpload(current) }, enabled = !publishingBusy && episodeInput.isNotBlank() && episodeTitle.isNotBlank() && selectedQualities.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                                        Text("إنشاء الحلقة وإرسال طلب الرفع")
                                    }
                                    OutlinedButton(onClick = { loadSeriesCatalog(current) }, enabled = !publishingBusy, modifier = Modifier.fillMaxWidth()) {
                                        Text("تحديث فهرس الحلقات")
                                    }
                                    if (current.role == "owner") {
                                        OutlinedButton(onClick = { showRoutingSettings = !showRoutingSettings }, modifier = Modifier.fillMaxWidth()) {
                                            Text(if (showRoutingSettings) "إخفاء إعدادات المصادر المتقدمة" else "إعدادات المصادر المتقدمة")
                                        }
                                        if (showRoutingSettings) {
                                    Divider()
                                    Text("توجيه حلقات كونان القديمة", style = MaterialTheme.typography.titleSmall)
                                    Text("الحلقات حتى الرقم المحدد تفتح رابط البوت الذي تديره هنا. ما بعده يعتمد على مصادر الفيديو والجودات المعتمدة داخل التطبيق.", style = MaterialTheme.typography.bodySmall)
                                    OutlinedTextField(legacyCutoff, { legacyCutoff = it.filter(Char::isDigit).take(5) }, Modifier.fillMaxWidth(), label = { Text("آخر رقم حلقة يوجّه إلى البوت") }, singleLine = true)
                                    OutlinedButton(onClick = { saveLegacyCutoff(current) }, enabled = !routingBusy, modifier = Modifier.fillMaxWidth()) { Text("حفظ قاعدة التوجيه") }
                                    OutlinedButton(
                                        onClick = { bootstrapLegacyEpisodes(current) },
                                        enabled = !routingBusy && selectedSeriesId.isNotBlank(),
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text("تجهيز خانات الحلقات القديمة حتى الحد") }
                                    OutlinedTextField(
                                        legacyEpisodeNumberLookup,
                                        { legacyEpisodeNumberLookup = it.filter(Char::isDigit).take(5) },
                                        Modifier.fillMaxWidth(),
                                        label = { Text("رقم الحلقة لإدارة رابطها") },
                                        singleLine = true
                                    )
                                    OutlinedButton(onClick = { loadLegacyEpisodeByNumber(current) }, enabled = !routingBusy && legacyEpisodeNumberLookup.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                                        Text("تحميل الحلقة بالرقم")
                                    }
                                    OutlinedTextField(legacyBotLink, { legacyBotLink = it.take(2048) }, Modifier.fillMaxWidth(), label = { Text("رابط بوت الحلقة المختارة (t.me/...?...start=...)") }, singleLine = true)
                                    OutlinedButton(onClick = { saveLegacyLink(current) }, enabled = !routingBusy && selectedEpisodeId.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                                        Text(if (legacyBotLink.isBlank()) "حذف رابط الحلقة المختارة" else "حفظ / استبدال رابط الحلقة")
                                    }
                                    OutlinedTextField(
                                        externalPlaybackUrl,
                                        { externalPlaybackUrl = it.take(2048) },
                                        Modifier.fillMaxWidth(),
                                        label = { Text("رابط فيديو مباشر للحلقات بعد حد البوت (HTTPS)") },
                                        singleLine = true
                                    )
                                    OutlinedButton(
                                        onClick = { saveExternalPlaybackSource(current) },
                                        enabled = !routingBusy && selectedEpisodeId.isNotBlank(),
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text(if (externalPlaybackUrl.isBlank()) "حذف مصدر الفيديو الخارجي" else "حفظ / استبدال مصدر الفيديو") }
                                    if (routingMessage.isNotBlank()) Text(routingMessage, color = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }
                                if (publishingMessage.isNotBlank()) Text(publishingMessage, color = MaterialTheme.colorScheme.primary)
                                if (publishingBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                                }
                            }
                        }
                    }
                }
                if (current.role in setOf("owner", "administrator", "editor")) {
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { showUploadQueue = !showUploadQueue }) { Text(if (showUploadQueue) "إخفاء طلبات الرفع" else "طلبات رفع الحلقات") }
                                if (showUploadQueue) {
                                Text("بعد رفع كل الجودات واعتماد البوت، افتح الطلب وانشر الحلقة لتظهر للمشاهدين.", style = MaterialTheme.typography.bodySmall)
                                OutlinedButton(onClick = { loadUploadRequests(current) }, enabled = !uploadQueueBusy) { Text("تحديث طلبات الرفع") }
                                if (uploadQueueMessage.isNotBlank()) Text(uploadQueueMessage, color = MaterialTheme.colorScheme.primary)
                                if (uploadQueueBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                                if (uploadRequests.isEmpty()) Text("لا توجد طلبات رفع مفتوحة حاليًا.", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    if (showUploadQueue) items(uploadRequests, key = { it.id }) { row ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(row.title, style = MaterialTheme.typography.titleSmall)
                                Text("الحالة: ${row.status} • ملفات مستلمة: ${row.receivedCount}", style = MaterialTheme.typography.bodySmall)
                                Text(if (row.telegramApproved) "اعتماد البوت: تم" else "اعتماد البوت: بانتظار", style = MaterialTheme.typography.bodySmall)
                                OutlinedButton(onClick = { loadUploadRequestDetail(current, row) }, enabled = !uploadQueueBusy) { Text("تفاصيل الطلب") }
                            }
                        }
                    }
                    selectedUploadRequest?.let { detail ->
                        item {
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("تفاصيل: ${detail.title}", style = MaterialTheme.typography.titleMedium)
                                    Text("الجودات المطلوبة: ${detail.expectedQualities.joinToString("، ")}")
                                    detail.expectedQualities.forEach { quality ->
                                        val state = when {
                                            quality in detail.readyQualities -> "جاهزة للمشاهدة"
                                            quality in detail.receivedQualities -> "وصل الملف — جارٍ التجهيز والفهرسة"
                                            else -> "بانتظار الملف"
                                        }
                                        Text("$quality — $state")
                                    }
                                    Text(if (detail.telegramApproved) "البوت اعتمد الطلب" else "لم يعتمد البوت الطلب بعد")
                                    val readyToPublish = detail.telegramApproved && detail.expectedQualities.isNotEmpty() &&
                                        detail.expectedQualities.all { it in detail.readyQualities } &&
                                        (if (detail.contentType == "movie") detail.catalogItemId.isNotBlank() else detail.entryId.isNotBlank())
                                    Button(onClick = { publishEpisodeFromRequest(current) }, enabled = readyToPublish && !uploadQueueBusy, modifier = Modifier.fillMaxWidth()) {
                                        Text("نشر الحلقة للمشاهدين")
                                    }
                                    TextButton(onClick = { selectedUploadRequest = null }) { Text("إغلاق التفاصيل") }
                                }
                            }
                        }
                    }
                }
                item { Text("طلبات الانضمام", style = MaterialTheme.typography.titleMedium) }
                if (requests.isEmpty()) item { Text("لا توجد طلبات معلّقة.") }
                items(requests, key = { it.id }) { row ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(row.username, style = MaterialTheme.typography.titleSmall)
                            Text(
                                row.telegramUsername?.let { "Telegram: @$it" } ?: "Telegram identity verified",
                                style = MaterialTheme.typography.bodySmall
                            )
                            var expanded by remember(row.id) { mutableStateOf(false) }
                            val availableRoles = listOf("editor", "moderator", "viewer")
                            Box {
                                OutlinedButton(onClick = { expanded = true }, enabled = !busy) {
                                    Text(chosenRoles[row.id] ?: "editor")
                                }
                                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                    availableRoles.forEach { role -> DropdownMenuItem(text = { Text(role) }, onClick = {
                                        chosenRoles = chosenRoles + (row.id to role); expanded = false
                                    }) }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { decide(row, false) }, enabled = !busy) { Text("رفض") }
                                Button(onClick = { decide(row, true) }, enabled = !busy) { Text("اعتماد") }
                            }
                        }
                    }
                }
                if (current.role == "owner" || current.role == "administrator") {
                    item { Spacer(Modifier.height(8.dp)); Text("حسابات الفريق", style = MaterialTheme.typography.titleMedium) }
                    items(members, key = { it.id }) { member ->
                        var showPasswordReset by remember(member.id) { mutableStateOf(false) }
                        var newStaffPassword by remember(member.id) { mutableStateOf("") }
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(Modifier.weight(1f)) {
                                        Text(member.username)
                                        Text(member.role, style = MaterialTheme.typography.bodySmall)
                                    }
                                    Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                                        if (current.role == "owner" && member.role !in setOf("owner", "administrator")) {
                                            TextButton(onClick = { promoteToManager(member) }, enabled = !busy) { Text("ترقية إلى مدير") }
                                        }
                                        if (member.role != "owner" && !(current.role == "administrator" && member.role == "administrator")) {
                                            Switch(checked = member.active, onCheckedChange = { setActive(member, it) }, enabled = !busy)
                                        }
                                    }
                                }
                                if (current.role == "owner" && (member.role != "owner" || member.username == current.username)) {
                                    TextButton(onClick = { showPasswordReset = !showPasswordReset }) {
                                        Text(if (showPasswordReset) "إلغاء تغيير كلمة المرور" else "إعادة تعيين كلمة المرور")
                                    }
                                    if (showPasswordReset) {
                                        OutlinedTextField(newStaffPassword, { newStaffPassword = it.take(128) },
                                            Modifier.fillMaxWidth(), label = { Text("كلمة المرور الجديدة (12 حرفًا على الأقل)") },
                                            visualTransformation = PasswordVisualTransformation(), singleLine = true)
                                        Button(onClick = {
                                            resetStaffPassword(current, member, newStaffPassword)
                                            newStaffPassword = ""
                                            showPasswordReset = false
                                        }, enabled = !busy && newStaffPassword.length >= 12, modifier = Modifier.fillMaxWidth()) {
                                            Text("حفظ كلمة المرور الجديدة")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.primary)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}
