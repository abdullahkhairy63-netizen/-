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
            onClose = { finish() },
            onOwnerReady = { token, name ->
                startActivity(Intent(this, StaffManagementActivity::class.java)
                    .putExtra("owner_token", token).putExtra("owner_name", name))
                finish()
            }
        ) } }
    }
}

private class OwnerSetupApi {
    private val http = OkHttpClient()
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val base = BuildConfig.TELECONNECT_API_BASE_URL.trimEnd('/')

    suspend fun call(path: String, method: String = "GET", body: JSONObject? = null, bootstrapToken: String? = null): JSONObject =
        withContext(Dispatchers.IO) {
            require(base.startsWith("https://")) { "عنوان خادم المنصة غير مضبوط في نسخة التطبيق." }
            val builder = Request.Builder().url(base + path).header("Accept", "application/json")
            if (!bootstrapToken.isNullOrBlank()) builder.header("X-Bootstrap-Token", bootstrapToken)
            if (method == "POST") builder.post((body ?: JSONObject()).toString().toRequestBody(jsonType)) else builder.get()
            http.newCall(builder.build()).execute().use { response ->
                val data = runCatching { JSONObject(response.body?.string().orEmpty()) }.getOrDefault(JSONObject())
                if (!response.isSuccessful) {
                    val reason = when (data.optString("error")) {
                        "owner_already_initialized" -> "تم تأسيس المنصة بالفعل. لا يمكن إنشاء مالك آخر."
                        "bootstrap_disabled" -> "إعدادات التأسيس ناقصة: تأكد من BOOTSTRAP_TOKEN وTELEGRAM_BOT_TOKEN في Cloudflare. تفعيل Webhook يأتي بعد إنشاء المالك."
                        "unauthorized" -> "رمز التأسيس غير صحيح."
                        "telegram_channel_verification_failed" -> "تعذر الوصول إلى بيانات القناة من تيليجرام. تأكد أن القناة موجودة وأن البوت مضاف، ثم أعد التحقق."
                        "owner_already_initialized_or_username_unavailable" -> "تم تسجيل المالك بالفعل أو اسم المستخدم مستخدم. حدّث حالة التأسيس قبل إعادة المحاولة."
                        "telegram_webhook_registration_failed" -> "القناة اتجهزت لكن تسجيل Webhook البوت فشل. راجع TELEGRAM_WEBHOOK_URL وTELEGRAM_WEBHOOK_SECRET في Cloudflare ثم أعد المحاولة."
                        "telegram_channel_ownership_not_verified" -> "الحساب ليس مالك القناة أو البوت ليس مشرفًا فيها."
                        "owner_setup_fields_invalid" -> "راجع اسم المستخدم وكلمة المرور وبيانات القناة."
                        "too_many_attempts" -> "محاولات كثيرة. انتظر قليلًا."
                        else -> "تعذر إكمال التأسيس (" + data.optString("error") + ")."
                    }
                    error(reason)
                }
                data
            }
        }
}

@Composable
private fun OwnerSetupScreen(
    session: TelegramUserSession,
    onTelegramLogin: () -> Unit,
    onClose: () -> Unit,
    onOwnerReady: (String, String) -> Unit
) {
    val api = remember { OwnerSetupApi() }
    val scope = rememberCoroutineScope()
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var bootstrapToken by remember { mutableStateOf("") }
    var botUsername by remember { mutableStateOf("") }
    var status by remember { mutableStateOf(session.status) }
    var ownerSetupAvailable by remember { mutableStateOf<Boolean?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    // Encrypted pending channel metadata survives closing/reopening this screen and app updates.
    var channel by remember { mutableStateOf(session.loadPendingStorageChannel()) }

    LaunchedEffect(Unit) {
        while (true) {
            status = session.status
            delay(500)
        }
    }
    LaunchedEffect(Unit) {
        runCatching {
            val state = api.call("/v1/setup/status")
            ownerSetupAvailable = state.optBoolean("owner_setup_available", false)
            botUsername = state.optString("telegram_bot_username").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
        }.onFailure { message = it.message ?: "تعذر الاتصال بالخادم." }
    }

    fun createOwner() {
        if (busy) return
        val currentChannel = channel
        if (username.trim().length !in 3..24 || password.length !in 12..128 ||
            bootstrapToken.isBlank() || botUsername.isBlank()) {
            message = "أكمل البيانات، وكلمة المرور لازم تكون 12 حرفًا على الأقل."
            return
        }
        scope.launch {
            busy = true
            message = ""
            try {
                val created = currentChannel ?: withContext(Dispatchers.IO) {
                    session.createPrivateStorageChannel("كونان المتحري الصغير | التخزين", botUsername)
                }.also { channel = it }
                api.call(
                    "/v1/setup/owner",
                    "POST",
                    JSONObject()
                        .put("username", username.trim())
                        .put("password", password)
                        .put("telegram_user_id", created.telegramUserId.toString())
                        .put("storage_chat_id", created.chatId.toString())
                        .put("storage_invite_link", created.inviteLink),
                    bootstrapToken
                )
                val login = api.call("/v1/auth/login", "POST", JSONObject()
                    .put("username", username.trim()).put("password", password))
                val token = login.getString("token")
                password = ""
                bootstrapToken = ""
                session.clearPendingStorageChannel()
                channel = null
                ownerSetupAvailable = false
                onOwnerReady(token, username.trim())
            } catch (e: Exception) {
                message = e.message ?: "تعذر تأسيس المنصة."
            } finally { busy = false }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("تأسيس المالك", style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = onClose) { Text("إغلاق") }
        }
        when (ownerSetupAvailable) {
            false -> Text("المنصة لها مالك بالفعل. تسجيل مالك إضافي غير متاح.")
            null -> Text("جارٍ التحقق من حالة المنصة…")
            true -> {
                Text(
                    if (channel == null)
                        "هننشئ قناة تخزين جديدة لحسابك الحالي. بيانات المحاولة القديمة مش هتستخدم."
                    else
                        "تم حفظ قناة التأسيس على الجهاز. لن ننشئ قناة أخرى؛ أكمل تأسيس المالك باستخدام القناة المحفوظة."
                )
                if (channel != null) {
                    Text("قناة التأسيس المحفوظة: " + channel!!.chatId, style = MaterialTheme.typography.bodySmall)
                }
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

                OutlinedTextField(username, { username = it }, Modifier.fillMaxWidth(), label = { Text("اسم دخول المالك") }, singleLine = true)
                OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("كلمة مرور الإدارة — 12 حرفًا على الأقل") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                Text("البوت المكتشف تلقائيًا: @$botUsername", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(bootstrapToken, { bootstrapToken = it }, Modifier.fillMaxWidth(), label = { Text("رمز التأسيس من Cloudflare") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)

                Button(
                    onClick = { createOwner() },
                    enabled = !busy && status.state == TelegramUserSession.AuthState.READY,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        when {
                            busy -> if (channel == null) "جارٍ إنشاء القناة وحفظها…" else "جارٍ إعادة التحقق وتأسيس المالك…"
                            channel != null -> "إعادة التحقق وإكمال تأسيس المالك"
                            else -> "إنشاء القناة وتأسيس المالك"
                        }
                    )
                }
            }
        }
        if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.primary)
        Text(
            "تأسيس المالك متاح مرة واحدة باستخدام رمز التأسيس.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}
