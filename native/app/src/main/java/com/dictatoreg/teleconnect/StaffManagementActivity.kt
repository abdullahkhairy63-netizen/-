package com.dictatoreg.teleconnect

import android.os.Bundle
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
private data class StaffRequestRow(val id: String, val username: String)
private data class StaffMemberRow(val id: String, val username: String, val role: String, val active: Boolean)

class StaffManagementActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { StaffManagementScreen(onClose = { finish() }) } }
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
                    val message = when (code) {
                        "invalid_credentials" -> "اسم المستخدم أو كلمة المرور غير صحيحة."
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
                        else -> "تعذر تنفيذ الطلب ($code)."
                    }
                    error(message)
                }
                data
            }
        }
}

@Composable
private fun StaffManagementScreen(onClose: () -> Unit) {
    val api = remember { StaffApi() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var session by remember { mutableStateOf<StaffSession?>(null) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var requestMode by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var requests by remember { mutableStateOf(emptyList<StaffRequestRow>()) }
    var members by remember { mutableStateOf(emptyList<StaffMemberRow>()) }
    var chosenRoles by remember { mutableStateOf(mapOf<String, String>()) }

    var botStatus by remember { mutableStateOf("لم يتم فحص اتصال البوت بعد.") }
    var botLink by remember { mutableStateOf("") }
    var channelInviteLink by remember { mutableStateOf("") }
    var botBusy by remember { mutableStateOf(false) }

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
                val pending = api.call("/v1/admin/staff-requests", token = current.token)
                    .optJSONArray("items") ?: JSONArray()
                requests = (0 until pending.length()).mapNotNull { i ->
                    pending.optJSONObject(i)?.let { StaffRequestRow(it.optString("id"), it.optString("username")) }
                }
                if (current.role == "owner" || current.role == "administrator") {
                    val list = api.call("/v1/admin/staff", token = current.token).optJSONArray("items") ?: JSONArray()
                    members = (0 until list.length()).mapNotNull { i ->
                        list.optJSONObject(i)?.let {
                            StaffMemberRow(it.optString("id"), it.optString("username"), it.optString("role"),
                                it.optInt("active") == 1 || it.optBoolean("active"))
                        }
                    }
                }
                if (current.role == "owner") checkBot(current)
                message = ""
            } catch (e: Exception) { message = e.message ?: "تعذر تحميل لوحة الإدارة." }
            finally { busy = false }
        }
    }

    fun submitAuth() {
        if (busy) return
        scope.launch {
            busy = true; message = ""
            try {
                if (requestMode) {
                    api.call("/v1/staff-requests", "POST", body = JSONObject()
                        .put("username", username.trim()).put("password", password))
                    password = ""
                    message = "طلبك اتبعت للمالك. الدخول متاح بعد الموافقة."
                } else {
                    val result = api.call("/v1/auth/login", "POST", body = JSONObject()
                        .put("username", username.trim()).put("password", password))
                    val user = result.optJSONObject("user") ?: JSONObject()
                    val current = StaffSession(result.getString("token"), user.optString("username"), user.optString("role"))
                    session = current
                    password = ""
                    loadDashboard(current)
                }
            } catch (e: Exception) { message = e.message ?: "تعذر إكمال العملية." }
            finally { busy = false }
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

    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (session == null) "دخول فريق المتحري" else "لوحة الإدارة", style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = onClose) { Text("إغلاق") }
        }
        if (session == null) {
            Text("حساب الإدارة منفصل تمامًا عن تسجيل الدخول بتليجرام.")
            OutlinedTextField(username, { username = it }, Modifier.fillMaxWidth(), label = { Text("اسم المستخدم") }, singleLine = true)
            OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("كلمة المرور") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
            Button(onClick = { submitAuth() }, enabled = !busy && username.isNotBlank() && password.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                Text(if (busy) "جارٍ التنفيذ…" else if (requestMode) "إرسال طلب الانضمام" else "تسجيل الدخول")
            }
            TextButton(onClick = { requestMode = !requestMode; message = "" }) {
                Text(if (requestMode) "لدي حساب معتمد — تسجيل الدخول" else "طلب الانضمام لفريق الإدارة")
            }
        } else {
            val current = session!!
            Text("مرحبًا ${current.username} • ${if (current.role == "owner") "المالك" else if (current.role == "administrator") "المدير" else current.role}")
            TextButton(onClick = { session = null; requests = emptyList(); members = emptyList() }) { Text("تسجيل الخروج") }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (current.role == "owner") {
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("ربط بوت تيليجرام", style = MaterialTheme.typography.titleMedium)
                                Text("التوكن وسر Webhook يظلان داخل Cloudflare Secrets فقط؛ لا تكتبهما في التطبيق أو ترسلهما في المحادثة.", style = MaterialTheme.typography.bodySmall)
                                if (botLink.isNotBlank()) {
                                    Text("رابط البوت: $botLink", style = MaterialTheme.typography.bodySmall)
                                    OutlinedButton(onClick = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(ClipData.newPlainText("Telegram bot link", botLink))
                                        Toast.makeText(context, "تم نسخ رابط البوت", Toast.LENGTH_SHORT).show()
                                    }) { Text("نسخ رابط البوت") }
                                } else {
                                    Text("رابط البوت سيظهر بعد ضبط اسم البوت أو توكن صالح في Cloudflare.", style = MaterialTheme.typography.bodySmall)
                                }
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
                if (current.role in listOf("owner", "administrator", "editor")) {
                    item { StaffNumberedSlots(api, current.token) }
                }
                item { Text("طلبات الانضمام", style = MaterialTheme.typography.titleMedium) }
                if (requests.isEmpty()) item { Text("لا توجد طلبات معلّقة.") }
                items(requests, key = { it.id }) { row ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(row.username, style = MaterialTheme.typography.titleSmall)
                            var expanded by remember(row.id) { mutableStateOf(false) }
                            val availableRoles = if (current.role == "owner") listOf("administrator", "editor", "moderator", "viewer") else listOf("editor", "moderator", "viewer")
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
        if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.primary)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}


// Number slots are administrative drafts, not published viewer entries.
@Composable
private fun StaffNumberedSlots(api: StaffApi, token: String) {
    val scope = rememberCoroutineScope()
    var type by remember { mutableStateOf("episodes") }
    var start by remember { mutableIntStateOf(1) }
    var selected by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    val limit = if (type == "episodes") 1225 else 1000
    var editId by remember { mutableStateOf<String?>(null) }
    var confirmArchive by remember { mutableStateOf(false) }
    var editTitle by remember { mutableStateOf("") }
    var editSynopsis by remember { mutableStateOf("") }
    fun allocate(number: Int?) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val body = JSONObject().put("type", type)
                if (number != null) body.put("number", number)
                val response = api.call("/v1/admin/catalog/slots", "POST", token, body)
                val entry = response.getJSONObject("entry")
                result = "${entry.optString("title")} — مسودة"
                editId = entry.getString("id")
                editTitle = entry.optString("title")
                editSynopsis = entry.optString("synopsis").takeUnless { it == "null" }.orEmpty()
                selected = null
            } catch (e: Exception) {
                result = e.message ?: "تعذر فتح الخانة."
            } finally { busy = false }
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("خانات الحلقات والفصول", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { type = "episodes"; start = 1 }, enabled = !busy) { Text("الحلقات") }
                OutlinedButton(onClick = { type = "manga"; start = 1 }, enabled = !busy) { Text("المانجا") }
            }
            Text("الخانات $start – ${minOf(start + 19, limit)}")
            for (row in 0 until 4) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (col in 0 until 5) {
                        val n = start + row * 5 + col
                        if (n <= limit) {
                            OutlinedButton(onClick = { selected = n }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("$n", maxLines = 1) }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { start = maxOf(1, start - 20) }, enabled = start > 1 && !busy) { Text("السابق") }
                TextButton(onClick = { start += 20 }, enabled = start + 20 <= limit && !busy) { Text("التالي") }
            }
            Button(onClick = { allocate(null) }, enabled = !busy) { Text("إضافة الرقم التالي") }
            if (result.isNotBlank()) Text(result)
        }
    }
    editId?.let { id ->
        AlertDialog(onDismissRequest = { if (!busy) editId = null },
            title = { Text("تعديل المسودة") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(editTitle, { editTitle = it }, label = { Text("العنوان") })
                    OutlinedTextField(editSynopsis, { editSynopsis = it }, label = { Text("الوصف") })
                }
            },
            confirmButton = { TextButton(enabled = !busy && editTitle.isNotBlank(), onClick = {
                busy = true
                scope.launch {
                    try {
                        api.call("/v1/admin/catalog/entries/$id", "PATCH", token,
                            JSONObject().put("title", editTitle).put("synopsis", editSynopsis))
                        result = "تم حفظ المسودة."
                        editId = null
                    } catch (e: Exception) { result = e.message ?: "تعذر الحفظ." }
                    finally { busy = false }
                }
            }) { Text("حفظ") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmArchive = true }, enabled = !busy) { Text("إزالة من العرض") }
                    TextButton(onClick = { editId = null }, enabled = !busy) { Text("إلغاء") }
                }
            })
        if (confirmArchive) {
            AlertDialog(onDismissRequest = { if (!busy) confirmArchive = false },
                title = { Text("إزالة المحتوى من العرض؟") },
                text = { Text("سيتم أرشفة الخانة دون حذف ملفات تيليجرام.") },
                confirmButton = { TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            api.call("/v1/admin/catalog/entries/$id/archive", "POST", token, JSONObject())
                            result = "تمت أرشفة الخانة."
                            editId = null
                            confirmArchive = false
                        } catch (e: Exception) { result = e.message ?: "تعذرت الأرشفة."; confirmArchive = false }
                        finally { busy = false }
                    }
                }) { Text("تأكيد الأرشفة") } },
                dismissButton = { TextButton(onClick = { confirmArchive = false }, enabled = !busy) { Text("إلغاء") } })
        }
    }
    selected?.let { n ->
        AlertDialog(onDismissRequest = { if (!busy) selected = null },
            title = { Text(if (type == "episodes") "الحلقة $n" else "الفصل $n") },
            text = { Text("فتح أو إنشاء مسودة لهذه الخانة؟") },
            confirmButton = { TextButton(onClick = { allocate(n) }, enabled = !busy) { Text("فتح المسودة") } },
            dismissButton = { TextButton(onClick = { selected = null }, enabled = !busy) { Text("إلغاء") } })
    }
}
