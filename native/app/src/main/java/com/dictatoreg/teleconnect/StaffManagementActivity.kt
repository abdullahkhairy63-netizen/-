package com.dictatoreg.teleconnect

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.activity.ComponentActivity
import coil.compose.AsyncImage
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.animation.animateContentSize
import androidx.activity.compose.setContent
import android.os.Bundle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private data class StaffSession(val token: String, val refreshToken: String, val username: String, val role: String)
private data class StaffRequestRow(val id: String, val username: String)
private data class StaffMemberRow(val id: String, val username: String, val role: String, val active: Boolean)
private data class ContentRequestRow(
    val id: String, val kind: String, val status: String, val title: String,
    val slot: String, val submissions: List<String>
)
private data class StaffCatalogRow(val id: String, val targetType: String, val targetId: String, val title: String, val subtitle: String)

class StaffManagementActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { StaffManagementScreen(this, onClose = { finish() }) } }
    }
}

private class StaffSessionStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("staff_session_secure", Context.MODE_PRIVATE)
    fun save(session: StaffSession) {
        val payload = JSONObject().put("access", session.token).put("refresh", session.refreshToken)
            .put("username", session.username).put("role", session.role).toString().toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        prefs.edit().putString("session", Base64.encodeToString(cipher.iv + cipher.doFinal(payload), Base64.NO_WRAP)).apply()
    }
    fun load(): StaffSession? = runCatching {
        val encoded = prefs.getString("session", null) ?: return null
        val raw = Base64.decode(encoded, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw.copyOfRange(0, 12)))
        val data = JSONObject(cipher.doFinal(raw.copyOfRange(12, raw.size)).toString(Charsets.UTF_8))
        StaffSession(data.getString("access"), data.getString("refresh"), data.getString("username"), data.getString("role"))
    }.getOrNull()
    fun clear() { prefs.edit().remove("session").apply() }
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }
    private companion object { const val KEY_ALIAS = "detective.staff.session.v1" }
}

private class StaffApi(context: Context) {
    private val http = OkHttpClient()
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val base = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val key = BuildConfig.SUPABASE_PUBLISHABLE_KEY
    private val store = StaffSessionStore(context)

    private suspend fun post(path: String, body: JSONObject, token: String? = null): JSONObject =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            require(base.startsWith("https://") && key.isNotBlank()) { "إعدادات Supabase غير مكتملة." }
            val request = Request.Builder().url(base + path).header("Accept", "application/json")
                .header("apikey", key).header("Authorization", "Bearer " + (token ?: key))
                .post(body.toString().toRequestBody(jsonType)).build()
            http.newCall(request).execute().use { response ->
                val data = runCatching { JSONObject(response.body?.string().orEmpty()) }.getOrDefault(JSONObject())
                if (!response.isSuccessful) {
                    val code = data.optString("error").ifBlank { data.optString("msg") }
                        .ifBlank { data.optString("message") }.ifBlank { data.optString("code") }
                        .ifBlank { response.header("sb-error-code").orEmpty() }
                        .ifBlank { if (response.code == 401) "unauthorized" else "" }
                    val message = when (code) {
                        "invalid_credentials", "invalid_grant" -> "اسم المستخدم أو كلمة المرور غير صحيحة."
                        "invalid_shared_password" -> "كلمة مرور الفريق المشتركة غير صحيحة."
                        "unauthorized", "UNAUTHORIZED_ASYMMETRIC_JWT" -> "انتهت الجلسة أو تعذر التحقق من رمز الدخول."
                        "forbidden", "owner_only" -> "حسابك لا يملك صلاحية هذا الإجراء."
                        "staff_inactive", "pending" -> "طلبك قيد المراجعة. انتظر موافقة الإدارة."
                        "request_not_pending" -> "الطلب لم يعد معلّقًا."
                        "administrator_exists" -> "يوجد مدير بالفعل؛ لا يمكن تعيين مدير ثانٍ."
                        "storage_channel_not_ready" -> "قناة التخزين لم تجهز بعد أو لم يتم التحقق من البوت."
                        "active_request_exists" -> "يوجد طلب رفع مفتوح بالفعل. أكمل رفعه واكتب /done أولًا."
                        "telegram_request_send_failed" -> "تعذر إرسال طلب الرفع إلى قناة التخزين."
                        "no_submissions" -> "لم يصل أي ملف لهذا الطلب بعد."
                        "invalid_request_state" -> "لا يمكن تنفيذ هذه الخطوة في حالة الطلب الحالية."
                        "no_approved_submissions", "no_verified_submissions" -> "لا توجد ملفات جاهزة لهذه الخطوة."
                        "no_usable_media" -> "الملفات المرفوعة لا تحتوي على وسيط مناسب لهذا النوع."
                        else -> "تعذر تنفيذ الطلب (" + (code.ifBlank { response.code.toString() }) + ")."
                    }
                    error(message)
                }
                data
            }
        }

    private suspend fun invoke(action: String, token: String, extra: JSONObject = JSONObject()): JSONObject {
        val body = JSONObject(extra.toString()).put("action", action)
        return try {
            post("/functions/v1/staff-access", body, token)
        } catch (e: Exception) {
            if (!e.message.orEmpty().contains("انتهت الجلسة")) throw e
            val saved = store.load() ?: throw e
            val refreshed = post("/auth/v1/token?grant_type=refresh_token", JSONObject().put("refresh_token", saved.refreshToken))
            val access = refreshed.optString("access_token")
            val refresh = refreshed.optString("refresh_token")
            check(access.isNotBlank() && refresh.isNotBlank()) { "انتهت جلسة الإدارة. سجّل الدخول مجددًا." }
            store.save(saved.copy(token = access, refreshToken = refresh))
            post("/functions/v1/staff-access", body, access)
        }
    }

    suspend fun login(username: String, password: String): StaffSession {
        val clean = username.trim().lowercase()
        val auth = post("/auth/v1/token?grant_type=password",
            JSONObject().put("email", clean + "@staff.detectiveconan.app").put("password", password))
        val access = auth.optString("access_token")
        val refresh = auth.optString("refresh_token")
        check(access.isNotBlank() && refresh.isNotBlank()) { "تعذر إنشاء جلسة الإدارة." }
        val user = post("/functions/v1/staff-access", JSONObject().put("action", "me"), access)
            .optJSONObject("user") ?: error("بيانات الحساب غير مكتملة.")
        return StaffSession(access, refresh, user.optString("username"), user.optString("role")).also(store::save)
    }

    suspend fun restore(): StaffSession? {
        val saved = store.load() ?: return null
        return try {
            val user = invoke("me", saved.token).optJSONObject("user") ?: return null
            saved.copy(username = user.optString("username"), role = user.optString("role")).also(store::save)
        } catch (_: Exception) { null }
    }
    fun logout() { store.clear() }

    suspend fun submitRequest(username: String, password: String, sharedPassword: String) {
        post("/functions/v1/staff-access", JSONObject().put("action", "request")
            .put("username", username.trim()).put("password", password).put("shared_password", sharedPassword))
    }
    suspend fun pendingRequests(token: String): List<StaffRequestRow> {
        val rows = invoke("pending_requests", token).optJSONArray("items") ?: JSONArray()
        return (0 until rows.length()).mapNotNull { i -> rows.optJSONObject(i)?.let { StaffRequestRow(it.optString("id"), it.optString("username")) } }
    }
    suspend fun staff(token: String): List<StaffMemberRow> {
        val rows = invoke("staff", token).optJSONArray("items") ?: JSONArray()
        return (0 until rows.length()).mapNotNull { i -> rows.optJSONObject(i)?.let {
            StaffMemberRow(it.optString("id"), it.optString("username"), it.optString("role"), it.optBoolean("active"))
        } }
    }
    suspend fun decideStaff(token: String, id: String, approve: Boolean, role: String) {
        invoke("decide_request", token, JSONObject().put("id", id).put("approve", approve).put("role", role))
    }
    suspend fun setStaffActive(token: String, id: String, active: Boolean) {
        invoke("update_staff", token, JSONObject().put("id", id).put("active", active))
    }
    suspend fun storage(action: String, token: String, extra: JSONObject = JSONObject()): JSONObject {
        val body = JSONObject(extra.toString()).put("action", action)
        return post("/functions/v1/storage-channel", body, token)
    }

    suspend fun content(action: String, token: String, extra: JSONObject = JSONObject()): JSONObject {
        val body = JSONObject(extra.toString()).put("action", action)
        return try {
            post("/functions/v1/content-workflow", body, token)
        } catch (e: Exception) {
            if (!e.message.orEmpty().contains("انتهت الجلسة")) throw e
            val saved = store.load() ?: throw e
            val refreshed = post("/auth/v1/token?grant_type=refresh_token",
                JSONObject().put("refresh_token", saved.refreshToken))
            val access = refreshed.optString("access_token")
            val refresh = refreshed.optString("refresh_token")
            check(access.isNotBlank() && refresh.isNotBlank()) { "انتهت جلسة الإدارة. سجّل الدخول مجددًا." }
            store.save(saved.copy(token = access, refreshToken = refresh))
            post("/functions/v1/content-workflow", body, access)
        }
    }

    suspend fun archiveCatalog(token: String, row: StaffCatalogRow) {
        content("archive_catalog", token, JSONObject()
            .put("target_type", row.targetType).put("target_id", row.targetId))
    }
}

@Composable
private fun StaffManagementScreen(context: Context, onClose: () -> Unit) {
    val api = remember(context) { StaffApi(context) }
    val scope = rememberCoroutineScope()
    var session by remember { mutableStateOf<StaffSession?>(null) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var sharedPassword by remember { mutableStateOf("") }
    var requestMode by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var requests by remember { mutableStateOf(emptyList<StaffRequestRow>()) }
    var members by remember { mutableStateOf(emptyList<StaffMemberRow>()) }
    var contentRequests by remember { mutableStateOf(emptyList<ContentRequestRow>()) }
    var catalogRows by remember { mutableStateOf(emptyList<StaffCatalogRow>()) }
    var pendingArchive by remember { mutableStateOf<StaffCatalogRow?>(null) }
    var chosenRoles by remember { mutableStateOf(mapOf<String, String>()) }
    var storageChatId by remember { mutableStateOf("-1005871162289") }
    var storageTitle by remember { mutableStateOf("المتحري الصغير — التخزين") }
    var storageInvite by remember { mutableStateOf("https://t.me/+XlIG8mVriAszYTE0") }
    var storageRegistered by remember { mutableStateOf(false) }
    var adminPanel by remember { mutableStateOf("upload") }
    var characterName by remember { mutableStateOf("") }
    var characterBiography by remember { mutableStateOf("") }
    var characterImageUrl by remember { mutableStateOf("") }
    var showCharacterForm by remember { mutableStateOf(false) }
    var designTitle by remember { mutableStateOf("") }
    var designDescription by remember { mutableStateOf("") }
    var designImageUrl by remember { mutableStateOf("") }


    suspend fun refresh(current: StaffSession) {
        val errors = mutableListOf<String>()

        if (current.role in listOf("owner", "administrator")) {
            requests = runCatching { api.pendingRequests(current.token) }
                .onFailure { errors += "تعذر تحميل طلبات الفريق" }.getOrDefault(emptyList())
            members = runCatching { api.staff(current.token) }
                .onFailure { errors += "تعذر تحميل حسابات الفريق" }.getOrDefault(emptyList())
        } else {
            requests = emptyList()
            members = emptyList()
        }

        if (current.role in listOf("owner", "administrator", "editor")) {
            contentRequests = runCatching {
                val rows = api.content("list_requests", current.token).optJSONArray("items") ?: JSONArray()
                (0 until rows.length()).mapNotNull { i ->
                    val row = rows.optJSONObject(i) ?: return@mapNotNull null
                    if (row.optString("status") !in setOf("pending", "collecting", "ready_for_review", "approved", "verified")) return@mapNotNull null
                    val entry = row.optJSONObject("entry")
                    val subs = row.optJSONArray("submissions") ?: JSONArray()
                    val summaries = (0 until subs.length()).mapNotNull { index ->
                        subs.optJSONObject(index)?.let { sub ->
                            val label = sub.optString("quality_label").ifBlank { sub.optString("media_kind") }
                            val name = sub.optString("title").ifBlank { "ملف مرفوع" }
                            name + " • " + label
                        }
                    }
                    ContentRequestRow(row.optString("id"), row.optString("kind"), row.optString("status"),
                        row.optString("item_title"), entry?.optString("title").orEmpty(), summaries)
                }
            }.onFailure { errors += "تعذر تحميل طلبات المحتوى" }.getOrDefault(emptyList())
        } else contentRequests = emptyList()

        if (current.role in listOf("owner", "administrator")) {
            catalogRows = runCatching {
                val catalog = api.content("list_catalog", current.token).optJSONArray("items") ?: JSONArray()
                (0 until catalog.length()).mapNotNull { i ->
                    val row = catalog.optJSONObject(i) ?: return@mapNotNull null
                    StaffCatalogRow(row.optString("id"), row.optString("target_type"), row.optString("target_id"),
                        row.optString("title"), row.optString("subtitle"))
                }
            }.onFailure { errors += "تعذر تحميل قائمة حذف المحتوى" }.getOrDefault(emptyList())
        } else catalogRows = emptyList()

        if (errors.isNotEmpty()) message = errors.distinct().joinToString(" • ") + ". اضغط تحديث البيانات للمحاولة مرة أخرى."
    }

    LaunchedEffect(Unit) {
        val restored = api.restore()
        if (restored != null) {
            session = restored
            runCatching { refresh(restored) }.onFailure { message = it.message ?: "تعذر تحميل لوحة الإدارة." }
        }
    }

    fun runAction(block: suspend () -> Unit) {
        if (busy) return
        scope.launch {
            busy = true
            message = ""
            try { block() }
            catch (e: Exception) { message = e.message ?: "تعذر تنفيذ العملية." }
            finally { busy = false }
        }
    }

    fun submitAuth() = runAction {
        if (requestMode) {
            api.submitRequest(username, password, sharedPassword)
            password = ""; sharedPassword = ""
            message = "تم إرسال طلب الانضمام. لن يعمل الحساب قبل موافقة الإدارة."
        } else {
            val current = api.login(username, password)
            session = current
            password = ""
            refresh(current)
        }
    }

    fun decideStaff(row: StaffRequestRow, approve: Boolean) {
        val current = session ?: return
        runAction {
            api.decideStaff(current.token, row.id, approve, chosenRoles[row.id] ?: "editor")
            refresh(current)
            message = if (approve) "تم اعتماد " + row.username + "." else "تم رفض الطلب."
        }
    }

    fun setActive(member: StaffMemberRow, active: Boolean) {
        val current = session ?: return
        runAction { api.setStaffActive(current.token, member.id, active); refresh(current) }
    }

    fun createContentRequest(kind: String, number: Int? = null, title: String? = null) {
        val current = session ?: return
        runAction {
            val body = JSONObject().put("kind", kind)
            if (number != null && number > 0) body.put("entry_number", number)
            if (title != null) body.put("title", title)
            val result = api.content("create_request", current.token, body)
            refresh(current)
            message = "تم إرسال طلب الرفع إلى قناة التخزين: " + result.optString("slot") + "."
        }
    }

    fun createDesign() {
        val current = session ?: return
        runAction {
            require(designTitle.trim().length in 2..120) { "اكتب عنوان التصميم (من حرفين إلى 120 حرفًا)." }
            require(designDescription.length <= 4000) { "وصف التصميم طويل جدًا." }
            require(designImageUrl.trim().startsWith("https://") && designImageUrl.trim().length <= 2048) {
                "أدخل رابط صورة مباشرًا وآمنًا يبدأ بـ https://"
            }
            api.content("create_design", current.token, JSONObject()
                .put("title", designTitle.trim())
                .put("description", designDescription.trim())
                .put("image_url", designImageUrl.trim()))
            designTitle = ""
            designDescription = ""
            designImageUrl = ""
            refresh(current)
            message = "تم نشر التصميم في قسم التصاميم."
        }
    }

    fun createCharacter() {
        val current = session ?: return
        runAction {
            require(characterName.trim().length in 2..80) { "اكتب اسم الشخصية (من حرفين إلى 80 حرفًا)." }
            require(characterBiography.length <= 4000) { "النبذة طويلة جدًا." }
            require(characterImageUrl.isBlank() || characterImageUrl.trim().startsWith("https://")) { "رابط الصورة يجب أن يبدأ بـ https://" }
            api.content("create_character", current.token, JSONObject()
                .put("name", characterName.trim())
                .put("biography", characterBiography.trim())
                .put("image_url", characterImageUrl.trim()))
            characterName = ""
            characterBiography = ""
            characterImageUrl = ""
            showCharacterForm = false
            refresh(current)
            message = "تمت إضافة الشخصية ونشرها في دليل الشخصيات."
        }
    }

    fun contentAction(action: String, row: ContentRequestRow) {
        val current = session ?: return
        runAction {
            val result = when (action) {
                "approve" -> api.content("decide_request", current.token, JSONObject().put("request_id", row.id).put("approve", true))
                "reject" -> api.content("decide_request", current.token, JSONObject().put("request_id", row.id).put("approve", false))
                "cancel" -> api.content("cancel_request", current.token, JSONObject().put("request_id", row.id))
                "verify" -> api.content("verify_request", current.token, JSONObject().put("request_id", row.id))
                "publish" -> api.content("publish_request", current.token, JSONObject().put("request_id", row.id))
                else -> JSONObject()
            }
            refresh(current)
            val promptDeleted = result.optBoolean("request_message_deleted", true)
            message = when {
                action in listOf("cancel", "publish") && !promptDeleted ->
                    "تمت العملية، لكن تعذر حذف رسالة الطلب تلقائيًا. راجع رسالة الطلب في قناة التخزين."
                action == "approve" -> "تم اعتماد الطلب."
                action == "reject" -> "تم رفض الطلب."
                action == "verify" -> "تم التحقق من الملفات."
                action == "cancel" -> "تم إلغاء طلب الرفع وحذف رسالته من قناة التخزين."
                else -> "تم نشر المحتوى وحذف رسالة الطلب من قناة التخزين."
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (session == null) "دخول فريق المتحري" else "لوحة الإدارة", style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = onClose) { Text("إغلاق") }
        }
        if (message.isNotBlank()) {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Text(message, Modifier.fillMaxWidth().padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (session == null) {
            Text("حساب الإدارة منفصل عن حساب Telegram. الجلسة تُحفظ مشفرة على الجهاز.")
            OutlinedTextField(username, { username = it }, Modifier.fillMaxWidth(), label = { Text("اسم المستخدم") }, singleLine = true)
            OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("كلمة المرور") },
                visualTransformation = PasswordVisualTransformation(), singleLine = true)
            if (requestMode) OutlinedTextField(sharedPassword, { sharedPassword = it }, Modifier.fillMaxWidth(),
                label = { Text("كلمة مرور الفريق المشتركة") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
            Button(onClick = { submitAuth() }, enabled = !busy && username.isNotBlank() && password.isNotBlank() && (!requestMode || sharedPassword.isNotBlank()),
                modifier = Modifier.fillMaxWidth()) { Text(if (busy) "جارٍ التنفيذ…" else if (requestMode) "إرسال طلب الانضمام" else "تسجيل الدخول") }
            TextButton(onClick = { requestMode = !requestMode; message = "" }) {
                Text(if (requestMode) "لدي حساب معتمد — تسجيل الدخول" else "طلب الانضمام لفريق الإدارة")
            }
        } else {
            val current = session!!
            val roleLabel = when (current.role) {
                "owner" -> "المالك"; "administrator" -> "المدير"; "editor" -> "محرر"; "moderator" -> "مشرف"; else -> "مشاهد"
            }
            Text("مرحبًا " + current.username + " • " + roleLabel)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { runAction { refresh(current) } }, enabled = !busy) { Text("تحديث البيانات") }
                TextButton(onClick = { api.logout(); session = null; requests = emptyList(); members = emptyList(); contentRequests = emptyList() }) {
                    Text("تسجيل الخروج")
                }
            }
            val isManager = current.role in listOf("owner", "administrator")
            val panels = buildList {
                if (current.role in listOf("owner", "administrator", "editor")) {
                    add("upload" to "رفع المحتوى")
                    add("requests" to "طلبات المراجعة")
                }
                if (isManager) {
                    add("published" to "حذف المحتوى المنشور")
                    add("team" to "إدارة الفريق")
                }
                if (current.role == "owner") add("settings" to "إعدادات القناة")
                if (current.role in listOf("owner", "administrator")) add("designs" to "التصاميم")
            }
            Column(Modifier.fillMaxWidth().animateContentSize(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                panels.chunked(3).forEach { group ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        group.forEach { (key, label) ->
                            val selected = adminPanel == key
                            if (selected) Button(
                                onClick = { adminPanel = key },
                                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                                contentPadding = PaddingValues(horizontal = 7.dp, vertical = 8.dp)
                            ) { Text(label, maxLines = 2, style = MaterialTheme.typography.labelMedium) }
                            else OutlinedButton(
                                onClick = { adminPanel = key },
                                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                                contentPadding = PaddingValues(horizontal = 7.dp, vertical = 8.dp)
                            ) { Text(label, maxLines = 2, style = MaterialTheme.typography.labelMedium) }
                        }
                        repeat(3 - group.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().animateContentSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (adminPanel == "upload" && current.role in listOf("owner", "administrator")) {
                    item {
                        OutlinedButton(onClick = { showCharacterForm = !showCharacterForm },
                            modifier = Modifier.fillMaxWidth()) {
                            Text(if (showCharacterForm) "إغلاق إضافة شخصية" else "إضافة شخصية جديدة")
                        }
                    }
                    if (showCharacterForm) item {
                        Card(Modifier.fillMaxWidth().animateContentSize()) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Text("بيانات الشخصية", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                OutlinedTextField(characterName, { characterName = it }, Modifier.fillMaxWidth(),
                                    label = { Text("اسم الشخصية") }, singleLine = true)
                                OutlinedTextField(characterBiography, { characterBiography = it }, Modifier.fillMaxWidth(),
                                    label = { Text("نبذة الشخصية") }, minLines = 3)
                                OutlinedTextField(characterImageUrl, { characterImageUrl = it }, Modifier.fillMaxWidth(),
                                    label = { Text("رابط صورة الشخصية (اختياري)") }, singleLine = true)
                                Button(onClick = { createCharacter() }, enabled = !busy,
                                    modifier = Modifier.fillMaxWidth()) { Text("إضافة ونشر الشخصية") }
                            }
                        }
                    }
                }
                if (adminPanel == "designs" && current.role in listOf("owner", "administrator")) {
                    item {
                        Card(Modifier.fillMaxWidth().animateContentSize()) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Text("إضافة تصميم", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                Text("أضف صورة التصميم بعنوان ووصف، وستظهر مباشرة في قسم التصاميم.", style = MaterialTheme.typography.bodySmall)
                                OutlinedTextField(designTitle, { designTitle = it }, Modifier.fillMaxWidth(),
                                    label = { Text("عنوان التصميم") }, singleLine = true)
                                OutlinedTextField(designDescription, { designDescription = it }, Modifier.fillMaxWidth(),
                                    label = { Text("وصف التصميم (اختياري)") }, minLines = 2)
                                OutlinedTextField(designImageUrl, { designImageUrl = it }, Modifier.fillMaxWidth(),
                                    label = { Text("رابط صورة التصميم HTTPS") }, singleLine = true)
                                if (designImageUrl.startsWith("https://")) {
                                    AsyncImage(model = designImageUrl, contentDescription = "معاينة التصميم",
                                        modifier = Modifier.fillMaxWidth().height(190.dp),
                                        contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                                }
                                Button(onClick = { createDesign() }, enabled = !busy,
                                    modifier = Modifier.fillMaxWidth()) {
                                    Text(if (busy) "جارٍ النشر…" else "نشر التصميم")
                                }
                            }
                        }
                    }
                }
                if (current.role in listOf("owner", "administrator", "editor") && adminPanel == "upload") {
                    item {
                        StaffNumberedSlots(
                            busy = busy,
                            onCreateRequest = { kind, number -> createContentRequest(kind, number) },
                            onCreateStandalone = { kind ->
                                val title = when (kind) {
                                    "news" -> "خبر جديد"; "movie" -> "فيلم جديد"; "special" -> "حلقة خاصة جديدة"; "ova" -> "OVA جديدة"; else -> "محتوى جديد"
                                }
                                createContentRequest(kind, title = title)
                            }
                        )
                    }
                }
                if (current.role == "owner" && adminPanel == "settings") {
                    item {
                        Card(Modifier.fillMaxWidth().animateContentSize()) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("ربط قناة التخزين", style = MaterialTheme.typography.titleMedium)
                                Text("أدخل بيانات القناة الخاصة، ثم سجّلها في Supabase وتحقق من صلاحيات البوت.")
                                OutlinedTextField(
                                    value = storageChatId, onValueChange = { storageChatId = it },
                                    modifier = Modifier.fillMaxWidth(), label = { Text("رقم القناة (chat_id)") },
                                    singleLine = true
                                )
                                OutlinedTextField(
                                    value = storageTitle, onValueChange = { storageTitle = it },
                                    modifier = Modifier.fillMaxWidth(), label = { Text("اسم القناة") },
                                    singleLine = true
                                )
                                OutlinedTextField(
                                    value = storageInvite, onValueChange = { storageInvite = it },
                                    modifier = Modifier.fillMaxWidth(), label = { Text("رابط الدعوة الخاص") },
                                    singleLine = true
                                )
                                Button(
                                    onClick = {
                                        runAction {
                                            require(storageChatId.trim().matches(Regex("-?[0-9]{5,20}"))) { "رقم القناة غير صحيح." }
                                            require(storageTitle.isNotBlank()) { "اكتب اسم القناة." }
                                            require(storageInvite.trim().startsWith("https://t.me/+")) { "أدخل رابط الدعوة الخاص الذي يبدأ بـ https://t.me/+" }
                                            api.storage("register", current.token, JSONObject()
                                                .put("chat_id", storageChatId.trim())
                                                .put("channel_title", storageTitle.trim())
                                                .put("invite_link", storageInvite.trim()))
                                            storageRegistered = true
                                            message = "تم تسجيل القناة. اضغط «التحقق من البوت» للتأكد من صلاحياته."
                                        }
                                    },
                                    enabled = !busy && current.role == "owner" && storageInvite.isNotBlank(),
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(if (busy) "جارٍ التسجيل…" else "تسجيل وربط القناة") }
                                OutlinedButton(
                                    onClick = {
                                        runAction {
                                            api.storage("verify_bot", current.token)
                                            storageRegistered = true
                                            message = "تم التحقق من البوت وصلاحية النشر بنجاح."
                                        }
                                    },
                                    enabled = !busy,
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(if (busy) "جارٍ التحقق…" else "التحقق من البوت") }
                            }
                        }
                    }
                }
                if (current.role in listOf("owner", "administrator", "editor") && adminPanel == "requests") {
                    item { Text("طلبات المحتوى ومراجعتها", style = MaterialTheme.typography.titleMedium) }
                    if (contentRequests.isEmpty()) item { Text("لا توجد طلبات محتوى حتى الآن.") }
                    items(contentRequests, key = { it.id }) { row ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(row.title.ifBlank { "محتوى جديد" }, style = MaterialTheme.typography.titleSmall)
                                Text(listOf(row.kind, row.slot, row.status).filter(String::isNotBlank).joinToString(" • "),
                                    style = MaterialTheme.typography.bodySmall)
                                row.submissions.forEach { Text("• " + it, style = MaterialTheme.typography.bodySmall) }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    when (row.status) {
                                        "pending", "collecting" -> {
                                            TextButton(onClick = { contentAction("cancel", row) }, enabled = !busy) { Text("إلغاء الرفع") }
                                        }
                                        "ready_for_review" -> {
                                            OutlinedButton(onClick = { contentAction("approve", row) }, enabled = !busy) { Text("اعتماد") }
                                            TextButton(onClick = { contentAction("reject", row) }, enabled = !busy) { Text("رفض") }
                                        }
                                        "approved" -> if (current.role in listOf("owner", "administrator")) {
                                            Button(onClick = { contentAction("verify", row) }, enabled = !busy) { Text("تحقق من الملفات") }
                                        }
                                        "verified" -> if (current.role in listOf("owner", "administrator")) {
                                            Button(onClick = { contentAction("publish", row) }, enabled = !busy) { Text("نشر المحتوى") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (current.role in listOf("owner", "administrator") && adminPanel == "published") {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("اختر محتوى منشورًا لحذفه", style = MaterialTheme.typography.titleMedium)
                            Text("اختر عنصرًا لإخفائه من التطبيق. ملف تيليجرام الأصلي يظل محفوظًا.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (catalogRows.isEmpty()) item { Text("لا يوجد محتوى منشور لإدارته.") }
                    items(catalogRows, key = { it.id }) { row ->
                        Card(Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(Modifier.weight(1f)) {
                                    Text(row.title, style = MaterialTheme.typography.titleSmall)
                                    Text(row.subtitle, style = MaterialTheme.typography.bodySmall)
                                }
                                TextButton(
                                    onClick = { pendingArchive = row },
                                    enabled = !busy,
                                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                                ) { Text("حذف المحتوى") }
                            }
                        }
                    }
                }
                if (current.role in listOf("owner", "administrator") && adminPanel == "team") {
                    item { Text("طلبات انضمام الفريق", style = MaterialTheme.typography.titleMedium) }
                    if (requests.isEmpty()) item { Text("لا توجد طلبات معلّقة.") }
                    items(requests, key = { it.id }) { row ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(row.username, style = MaterialTheme.typography.titleSmall)
                                var expanded by remember(row.id) { mutableStateOf(false) }
                                val availableRoles = if (current.role == "owner")
                                    listOf("administrator", "editor", "moderator", "viewer")
                                else listOf("editor", "moderator", "viewer")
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
                                    OutlinedButton(onClick = { decideStaff(row, false) }, enabled = !busy) { Text("رفض") }
                                    Button(onClick = { decideStaff(row, true) }, enabled = !busy) { Text("اعتماد") }
                                }
                            }
                        }
                    }
                    item { Text("حسابات الفريق", style = MaterialTheme.typography.titleMedium) }
                    items(members, key = { it.id }) { member ->
                        Card(Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(Modifier.weight(1f)) {
                                    Text(member.username)
                                    Text(member.role, style = MaterialTheme.typography.bodySmall)
                                }
                                if (member.role != "owner" && !(current.role == "administrator" && member.role == "administrator")) {
                                    Switch(checked = member.active, onCheckedChange = { setActive(member, it) }, enabled = !busy)
                                }
                            }
                        }
                    }
                }
            }
        }
        pendingArchive?.let { row ->
            AlertDialog(
                onDismissRequest = { pendingArchive = null },
                title = { Text("حذف المحتوى من التطبيق؟") },
                text = { Text("سيختفي «" + row.title + "» من الكتالوج. ملف تيليجرام الأصلي لن يُحذف من قناة التخزين.") },
                confirmButton = {
                    TextButton(onClick = {
                        val current = session ?: return@TextButton
                        pendingArchive = null
                        runAction {
                            api.archiveCatalog(current.token, row)
                            refresh(current)
                            message = "تم حذف المحتوى من التطبيق مع الاحتفاظ بالملف الأصلي في تيليجرام."
                        }
                    }, enabled = !busy) { Text("تأكيد الحذف") }
                },
                dismissButton = { TextButton(onClick = { pendingArchive = null }) { Text("إلغاء") } }
            )
        }
    }
}


@Composable
private fun StaffNumberedSlots(
    busy: Boolean,
    onCreateRequest: (String, Int) -> Unit,
    onCreateStandalone: (String) -> Unit
) {
    var type by remember { mutableStateOf("episodes") }
    var start by remember { mutableIntStateOf(1) }
    var selected by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    val limit = if (type == "episodes") 1225 else 1000
    val sectionTitle = if (type == "episodes") "الحلقات" else "فصول المانجا"

    Card(
        Modifier.fillMaxWidth(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("إضافة محتوى", style = MaterialTheme.typography.titleLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                Text("اختار الخانة التي تريد رفع ملفها إلى قناة التخزين.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("episodes" to "الحلقات", "manga" to "المانجا").forEach { (value, label) ->
                    val active = type == value
                    if (active) {
                        Button(
                            onClick = { type = value; start = 1; selected = 0 },
                            modifier = Modifier.weight(1f),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                        ) { Text(label) }
                    } else {
                        OutlinedButton(
                            onClick = { type = value; start = 1; selected = 0 },
                            modifier = Modifier.weight(1f),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                        ) { Text(label) }
                    }
                }
            }
            Text(sectionTitle + " • الخانات " + start + " – " + minOf(start + 19, limit),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (row in 0 until 4) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (col in 0 until 5) {
                        val number = start + row * 5 + col
                        if (number <= limit) {
                            OutlinedButton(
                                onClick = { selected = number; confirm = true },
                                enabled = !busy,
                                modifier = Modifier.weight(1f).height(44.dp),
                                contentPadding = PaddingValues(0.dp),
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                            ) { Text("$number", maxLines = 1) }
                        } else {
                            Spacer(Modifier.weight(1f).height(44.dp))
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { start = maxOf(1, start - 20) }, enabled = start > 1) { Text("السابق") }
                TextButton(onClick = { start = minOf(limit - 19, start + 20) }, enabled = start + 20 <= limit) { Text("التالي") }
            }
            Button(
                onClick = { onCreateRequest("episode", -1) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
            ) { Text("إضافة الحلقة التالية (1226+)") }
            Divider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("محتوى آخر", style = MaterialTheme.typography.titleSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("news" to "خبر", "movie" to "فيلم", "special" to "خاص", "ova" to "OVA").forEach { (kind, label) ->
                    OutlinedButton(
                        onClick = { onCreateStandalone(kind) },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                    ) { Text(label, maxLines = 1) }
                }
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(if (type == "episodes") "إضافة الحلقة $selected" else "إضافة الفصل $selected") },
            text = { Text("هيتعمل طلب رفع مرتبط بالخانة دي، وبعدها البوت هيبعت تعليمات الرفع لقناة التخزين.") },
            confirmButton = {
                Button(onClick = {
                    onCreateRequest(if (type == "episodes") "episode" else "chapter", selected)
                    confirm = false
                }, enabled = !busy) { Text(if (busy) "جارٍ إرسال الطلب…" else "إرسال طلب الرفع") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("إلغاء") } }
        )
    }
}
