package com.dictatoreg.teleconnect

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.dictatoreg.teleconnect.telegram.TelegramAccountLoginActivity
import com.dictatoreg.teleconnect.telegram.TelegramSessionProvider
import com.dictatoreg.teleconnect.telegram.TelegramUserSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

class OwnerSetupActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val session = TelegramSessionProvider.get(this)
        if (session.status.state == TelegramUserSession.AuthState.STOPPED) session.startSavedSession()
        setContent { MaterialTheme { OwnerSetupScreen(
            session = session,
            onTelegramLogin = { startActivity(Intent(this, TelegramAccountLoginActivity::class.java)) },
            onClose = { finish() }
        ) } }
    }
}

private class OwnerSetupApi {
    private val http = OkHttpClient()
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val base = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val key = BuildConfig.SUPABASE_PUBLISHABLE_KEY

    private suspend fun post(path: String, body: JSONObject, accessToken: String? = null): JSONObject =
        withContext(Dispatchers.IO) {
            require(base.startsWith("https://") && key.isNotBlank()) { "إعدادات Supabase غير مكتملة." }
            val request = Request.Builder().url(base + path)
                .header("Accept", "application/json")
                .header("apikey", key)
                .header("Authorization", "Bearer " + (accessToken ?: key))
                .post(body.toString().toRequestBody(jsonType)).build()
            http.newCall(request).execute().use { response ->
                val data = runCatching { JSONObject(response.body?.string().orEmpty()) }.getOrDefault(JSONObject())
                if (!response.isSuccessful) {
                    val errorCode = data.optString("error").ifBlank { data.optString("code") }
                    val message = when (errorCode) {
                        "owner_already_initialized" -> "المالك موجود بالفعل. سجّل الدخول بحسابه الحالي."
                        "unauthorized" -> "رمز التأسيس غير صحيح."
                        "owner_only" -> "هذا الإجراء متاح للمالك فقط."
                        "storage_channel_save_failed" -> "تعذر حفظ قناة التخزين في Supabase."
                        "bot_admin_post_permission_required" -> "أضف البوت كمشرف وفعّل له صلاحية نشر الرسائل."
                        "telegram_bot_verification_failed" -> "تعذر الوصول إلى البوت أو التحقق من عضويته."
                        "telegram_bot_not_configured" -> "رمز البوت غير مضبوط في إعدادات Supabase."
                        "storage_channel_not_registered" -> "قناة التخزين غير مسجلة في Supabase."
                        "storage_channel_update_failed" -> "تم التحقق من البوت لكن تعذر حفظ حالة التحقق."
                        "owner_password_reset_failed" -> "تعذر تحديث كلمة مرور حساب المالك."
                        "owner_activation_failed" -> "تم تحديث كلمة المرور لكن تعذر تفعيل حساب المالك."
                        "owner_session_creation_failed" -> "تم تحديث الحساب لكن تعذر إنشاء جلسة المالك."
                        else -> "تعذر إكمال العملية في Supabase (" +
                            errorCode.ifBlank { data.optString("error_description").ifBlank { "HTTP ${response.code}" } } + ")."
                    }
                    error(message)
                }
                data
            }
        }

    suspend fun status(): JSONObject =
        post("/functions/v1/staff-access", JSONObject().put("action", "status"))

    suspend fun bootstrap(username: String, password: String, secret: String): JSONObject =
        post("/functions/v1/staff-access", JSONObject()
            .put("action", "bootstrap").put("username", username)
            .put("password", password).put("bootstrap_secret", secret))

    suspend fun login(username: String, password: String): JSONObject {
        val clean = username.trim().lowercase()
        return post("/auth/v1/token?grant_type=password",
            JSONObject().put("email", "$clean@staff.detectiveconan.app").put("password", password))
    }

    suspend fun registerChannel(channel: TelegramUserSession.StorageChannel, accessToken: String) {
        post("/functions/v1/storage-channel", JSONObject()
            .put("action", "register")
            .put("chat_id", channel.chatId.toString())
            .put("channel_title", "كونان المتحري الصغير | التخزين")
            .put("invite_link", channel.inviteLink), accessToken)
    }

    suspend fun verifyBot(accessToken: String): JSONObject =
        post("/functions/v1/storage-channel", JSONObject().put("action", "verify_bot"), accessToken)
}

@Composable
private fun OwnerSetupScreen(
    session: TelegramUserSession,
    onTelegramLogin: () -> Unit,
    onClose: () -> Unit
) {
    val api = remember { OwnerSetupApi() }
    val scope = rememberCoroutineScope()
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var bootstrapSecret by remember { mutableStateOf("") }
    var status by remember { mutableStateOf(session.status) }
    var ownerInitialized by remember { mutableStateOf(false) }
    var ownerSetupAvailable by remember { mutableStateOf<Boolean?>(null) }
    var storageConnected by remember { mutableStateOf(false) }
    var botVerified by remember { mutableStateOf(false) }
    var ownerAccessToken by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var channel by remember { mutableStateOf<TelegramUserSession.StorageChannel?>(null) }

    LaunchedEffect(Unit) {
        while (true) {
            status = session.status
            delay(500)
        }
    }
    LaunchedEffect(Unit) {
        runCatching {
            val state = api.status()
            ownerInitialized = state.optBoolean("owner_initialized", false)
            ownerSetupAvailable = state.optBoolean("owner_setup_available", false)
            storageConnected = state.optBoolean("storage_channel_connected", false)
            botVerified = state.optBoolean("storage_channel_verified", false)
        }.onFailure { message = it.message ?: "تعذر الاتصال بـSupabase." }
    }

    fun setupStorage() {
        if (busy) return
        val cleanUsername = username.trim()
        if (cleanUsername.length !in 3..24 || password.length !in 12..128 ||
            (!ownerInitialized && bootstrapSecret.isBlank())) {
            message = "أدخل اسم المستخدم وكلمة المرور، ورمز التأسيس مطلوب عند إنشاء المالك لأول مرة."
            return
        }
        if (status.state != TelegramUserSession.AuthState.READY) {
            message = "سجّل الدخول بحساب Telegram أولًا."
            return
        }
        scope.launch {
            busy = true
            message = ""
            try {
                val auth = if (ownerInitialized) api.login(cleanUsername, password)
                    else api.bootstrap(cleanUsername, password, bootstrapSecret)
                val token = auth.optString("access_token")
                check(token.isNotBlank()) { "Supabase لم يُرجع جلسة المالك." }
                ownerAccessToken = token
                ownerInitialized = true
                ownerSetupAvailable = false

                if (!storageConnected) {
                    val created = channel ?: withContext(Dispatchers.IO) {
                        session.createPrivateStorageChannel("كونان المتحري الصغير | التخزين")
                    }.also { channel = it }
                    api.registerChannel(created, token)
                    storageConnected = true
                    message = "تم إنشاء قناة التخزين وربطها بـSupabase. أضف البوت يدويًا كمشرف مع صلاحية نشر الرسائل، ثم اضغط «تحقق من البوت»."
                } else {
                    message = "تم تفعيل حساب المالك وربطه بالقناة المسجلة. أضف البوت كمشرف ثم اضغط «تحقق من البوت»."
                }
                password = ""
                bootstrapSecret = ""
            } catch (e: Exception) {
                message = e.message ?: "تعذر إكمال إعداد القناة."
            } finally { busy = false }
        }
    }

    fun verifyBot() {
        if (busy) return
        scope.launch {
            busy = true
            message = ""
            try {
                val token = if (ownerAccessToken.isNotBlank()) ownerAccessToken else {
                    check(username.isNotBlank() && password.length in 12..128) {
                        "أدخل اسم المالك وكلمة المرور الجديدة أولًا."
                    }
                    val auth = if (!ownerInitialized) {
                        check(bootstrapSecret.isNotBlank()) {
                            "رمز التأسيس مطلوب لإعادة تفعيل حساب المالك."
                        }
                        api.bootstrap(username.trim(), password, bootstrapSecret)
                    } else {
                        api.login(username.trim(), password)
                    }
                    auth.optString("access_token")
                }
                check(token.isNotBlank()) { "Supabase لم يُرجع جلسة المالك." }
                ownerAccessToken = token
                ownerInitialized = true
                ownerSetupAvailable = false
                val result = api.verifyBot(token)
                botVerified = true
                message = "تم التحقق من البوت @${result.optString("bot_username")} بنجاح."
            } catch (e: Exception) {
                message = e.message ?: "البوت لم يتم التحقق منه بعد."
            } finally { busy = false }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("إعداد المالك وقناة التخزين", style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = onClose) { Text("إغلاق") }
        }
        when {
            ownerSetupAvailable == null -> Text("جارٍ التحقق من حالة المنصة…")
            botVerified -> Text("قناة التخزين والبوت جاهزان. تقدر تستخدم التطبيق بشكل طبيعي.")
            else -> {
                Text(
                    if (ownerInitialized) "المالك موجود. سجّل الدخول بحسابه لربط قناة التخزين أو التحقق من البوت."
                    else "دي أول مرة فقط: هننشئ حساب المالك وقناة تخزين خاصة من حساب Telegram الحالي."
                )
                Text(
                    if (status.state == TelegramUserSession.AuthState.READY)
                        "حساب Telegram متصل وجاهز."
                    else "لازم تسجل دخول Telegram الأول. الجلسة هتفضل على جهازك فقط."
                )
                Button(
                    onClick = onTelegramLogin,
                    enabled = status.state != TelegramUserSession.AuthState.READY,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (status.state == TelegramUserSession.AuthState.READY) "Telegram متصل" else "تسجيل الدخول بتليجرام") }

                OutlinedTextField(username, { username = it }, Modifier.fillMaxWidth(),
                    label = { Text("اسم دخول المالك") }, singleLine = true)
                OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(),
                    label = { Text("كلمة مرور المالك — 12 حرفًا على الأقل") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true)
                if (!ownerInitialized) {
                    OutlinedTextField(bootstrapSecret, { bootstrapSecret = it }, Modifier.fillMaxWidth(),
                        label = { Text("رمز التأسيس من Supabase") },
                        visualTransformation = PasswordVisualTransformation(), singleLine = true)
                }

                if (!ownerInitialized || !storageConnected) {
                    Button(onClick = { setupStorage() },
                        enabled = !busy && status.state == TelegramUserSession.AuthState.READY,
                        modifier = Modifier.fillMaxWidth()) {
                        val buttonText = when {
                            busy -> "جارٍ إكمال الإعداد…"
                            !ownerInitialized && storageConnected -> "تفعيل حساب المالك"
                            !ownerInitialized -> "إنشاء حساب المالك وقناة التخزين"
                            else -> "ربط قناة التخزين"
                        }
                        Text(buttonText)
                    }
                }
                if (storageConnected) {
                    Text("تم تسجيل قناة التخزين في Supabase. أضف البوت يدويًا كمشرف مع صلاحية نشر الرسائل.")
                }
                if (storageConnected && !botVerified) {
                    Button(onClick = { verifyBot() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text(when {
                            busy -> "جارٍ التحقق…"
                            !ownerInitialized -> "تفعيل المالك والتحقق من البوت"
                            else -> "تحقق من البوت"
                        })
                    }
                }
            }
        }
        if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.primary)
        Text(
            "البوت لا ينشئ القناة ولا يُضاف تلقائيًا. حساب المالك ينشئ القناة، ثم تضيف البوت يدويًا، والتطبيق يتحقق من صلاحيته.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}
