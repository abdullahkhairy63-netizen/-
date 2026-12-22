package com.dictatoreg.teleconnect

import android.os.Bundle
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
private data class ApprovedContentRequest(val id: String, val itemTitle: String, val entryTitle: String?, val qualities: List<String>)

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
                if (current.role in listOf("owner", "administrator", "editor")) {
                    item { StaffNumberedSlots(api, current.token, current.role == "owner") }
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


// Number slots are administrative drafts, with a separate flow to attach bot-approved uploads.
@Composable
private fun StaffNumberedSlots(api: StaffApi, token: String, isOwner: Boolean) {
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
    var approvedTargetEntryId by remember { mutableStateOf<String?>(null) }
    var approvedTargetNumber by remember { mutableIntStateOf(0) }
    var approvedRequests by remember { mutableStateOf(emptyList<ApprovedContentRequest>()) }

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

    fun loadApprovedForSlot(number: Int) {
        if (!isOwner || busy) return
        busy = true
        scope.launch {
            try {
                val body = JSONObject().put("type", type).put("number", number)
                val slotResponse = api.call("/v1/admin/catalog/slots", "POST", token, body)
                val entry = slotResponse.getJSONObject("entry")
                val rows = api.call("/v1/admin/telegram/approved-requests", token = token)
                    .optJSONArray("items") ?: JSONArray()
                val grouped = linkedMapOf<String, MutableList<String>>()
                val titles = mutableMapOf<String, String>()
                val entryTitles = mutableMapOf<String, String?>()
                for (i in 0 until rows.length()) {
                    val row = rows.optJSONObject(i) ?: continue
                    val requestId = row.optString("upload_request_id")
                    if (requestId.isBlank()) continue
                    grouped.getOrPut(requestId) { mutableListOf() }.add(row.optString("quality_label").ifBlank { "جودة غير محددة" })
                    titles[requestId] = row.optString("item_title").ifBlank { "محتوى تيليجرام" }
                    entryTitles[requestId] = row.optString("entry_title").takeIf { it.isNotBlank() && it != "null" }
                }
                approvedRequests = grouped.map { (id, qualities) ->
                    ApprovedContentRequest(id, titles[id].orEmpty(), entryTitles[id], qualities.distinct())
                }
                approvedTargetEntryId = entry.getString("id")
                approvedTargetNumber = number
                selected = null
                if (approvedRequests.isEmpty()) result = "لا يوجد محتوى معتمد ينتظر الربط حاليًا."
            } catch (e: Exception) {
                result = e.message ?: "تعذر تحميل المحتوى المعتمد."
            } finally { busy = false }
        }
    }

    fun attachApproved(request: ApprovedContentRequest) {
        val entryId = approvedTargetEntryId ?: return
        if (busy) return
        busy = true
        scope.launch {
            try {
                api.call("/v1/admin/telegram/approved-requests/${request.id}/attach", "POST", token,
                    JSONObject().put("catalog_entry_id", entryId))
                result = "تم ربط المحتوى بالحَلقة ${approvedTargetNumber}. سيظهر بعد اكتمال الاستيراد."
                approvedTargetEntryId = null
                approvedRequests = emptyList()
            } catch (e: Exception) {
                result = e.message ?: "تعذر ربط المحتوى بالخانة."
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
            Button(onClick = { allocate(null) }, enabled = !busy) { Text(if (type == "episodes") "إضافة حلقة جديدة" else "إضافة فصل جديد") }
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
            text = { Text("اختار الإجراء المطلوب للخانة.") },
            confirmButton = {
                Row {
                    if (isOwner) TextButton(onClick = { loadApprovedForSlot(n) }, enabled = !busy) { Text("إضافة محتوى") }
                    TextButton(onClick = { allocate(n) }, enabled = !busy) { Text("فتح المسودة") }
                }
            },
            dismissButton = { TextButton(onClick = { selected = null }, enabled = !busy) { Text("إلغاء") } })
    }
    if (approvedTargetEntryId != null) {
        AlertDialog(onDismissRequest = { if (!busy) { approvedTargetEntryId = null; approvedRequests = emptyList() } },
            title = { Text("محتوى معتمد — الخانة $approvedTargetNumber") },
            text = {
                if (approvedRequests.isEmpty()) Text("لا توجد طلبات معتمدة جاهزة للربط.")
                else LazyColumn(Modifier.height(320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(approvedRequests, key = { it.id }) { request ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(request.itemTitle, style = MaterialTheme.typography.titleSmall)
                                request.entryTitle?.let { Text("المصدر الحالي: $it", style = MaterialTheme.typography.bodySmall) }
                                Text("الجودات: ${request.qualities.joinToString("، ")}", style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = { attachApproved(request) }, enabled = !busy) { Text("ربط بهذه الخانة") }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { approvedTargetEntryId = null; approvedRequests = emptyList() }, enabled = !busy) { Text("إغلاق") } })
    }
}
