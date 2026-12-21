package com.dictatoreg.teleconnect.telegram

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.dictatoreg.teleconnect.BuildConfig
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Viewer-owned Telegram login. All TDLib credentials and session data stay on this device. */
private fun fetchPlatformStorageInvite(baseUrl: String): String {
    require(baseUrl.startsWith("https://")) { "Storage API must use HTTPS" }
    val connection = (URL(baseUrl.trimEnd('/') + "/v1/telegram/storage").openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 12_000
        readTimeout = 20_000
        setRequestProperty("Accept", "application/json")
    }
    try {
        val status = connection.responseCode
        val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        check(status in 200..299) {
            if (status == 404) "قناة التخزين لم يتم تأسيسها بعد." else "تعذر جلب دعوة قناة التخزين (HTTP $status)."
        }
        return JSONObject(body).getString("invite_link")
    } finally {
        connection.disconnect()
    }
}

class TelegramAccountLoginActivity : ComponentActivity() {
    companion object {
        const val EXTRA_OWNER_SETUP_FLOW = "com.dictatoreg.teleconnect.extra.OWNER_SETUP_FLOW"
    }
    private val session by lazy { TelegramSessionProvider.get(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val configuredApiId = BuildConfig.TELEGRAM_API_ID.toIntOrNull()
        val configuredApiHash = BuildConfig.TELEGRAM_API_HASH
        val appApiConfigured = configuredApiId != null && configuredApiHash.isNotBlank()
        if (appApiConfigured) session.start(configuredApiId!!, configuredApiHash) else session.startSavedSession()
        setContent {
            MaterialTheme {
                var apiId by remember { mutableStateOf(BuildConfig.TELEGRAM_API_ID) }
                var apiHash by remember { mutableStateOf(BuildConfig.TELEGRAM_API_HASH) }
                var phone by remember { mutableStateOf("") }
                var code by remember { mutableStateOf("") }
                var password by remember { mutableStateOf("") }
                var status by remember { mutableStateOf(session.status) }
                var message by remember { mutableStateOf("") }
                var joining by remember { mutableStateOf(false) }
                var joinAttempt by remember { mutableIntStateOf(0) }
                var joinSucceeded by remember { mutableStateOf(false) }
                session.onStatusChanged = { next -> runOnUiThread { status = next } }

                val ownerSetupFlow = intent.getBooleanExtra(EXTRA_OWNER_SETUP_FLOW, false)
                LaunchedEffect(status.state, joinAttempt) {
                    if (status.state == TelegramUserSession.AuthState.READY && ownerSetupFlow) {
                        // The owner creates the storage channel after login; never try to join
                        // a platform channel that does not exist yet.
                        setResult(RESULT_OK)
                        finish()
                    } else if (status.state == TelegramUserSession.AuthState.READY && !joining && !joinSucceeded) {
                        joining = true
                        val joined = runCatching {
                            val link = withContext(Dispatchers.IO) {
                                fetchPlatformStorageInvite(BuildConfig.TELECONNECT_API_BASE_URL)
                            }
                            session.joinPrivateStorageChannel(link)
                        }
                        joined.onSuccess {
                            joinSucceeded = true
                            message = "تم تسجيل الدخول والانضمام لقناة التخزين الخاصة. جاري فتح مكتبة كونان…"
                            finish()
                        }.onFailure {
                            message = it.message ?: "تعذر الانضمام التلقائي لقناة التخزين."
                        }
                        joining = false
                    }
                }

                Surface(Modifier.fillMaxSize(), color = Color(0xFF0B0D12)) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("تسجيل الدخول بتليجرام", style = MaterialTheme.typography.headlineSmall, color = Color.White)
                        Text("حسابك أنت هو الذي يقرأ ملفات الحلقة مباشرة من تيليجرام. لا نرفع جلسة الدخول أو رقمك أو كود التحقق إلى خوادمنا.", color = Color(0xFFB8BECA))
                        if (!appApiConfigured && BuildConfig.DEBUG &&
                            (status.state == TelegramUserSession.AuthState.STOPPED ||
                                status.state == TelegramUserSession.AuthState.FAILED ||
                                status.state == TelegramUserSession.AuthState.CLOSED)
                        ) {
                            Text("إعداد مطور مؤقت: بيانات تطبيق تيليجرام تُضبط مرة واحدة للتطبيق، ولا يطلبها المستخدم في النسخة النهائية.", color = Color(0xFFFFC56D))
                            OutlinedTextField(apiId, { apiId = it.filter(Char::isDigit) }, Modifier.fillMaxWidth(), label = { Text("Telegram API ID") }, singleLine = true)
                            OutlinedTextField(apiHash, { apiHash = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Telegram API Hash") }, singleLine = true)
                            Button(
                                onClick = { runCatching { session.start(apiId.toInt(), apiHash) }.onFailure { message = it.message ?: "تعذر بدء الاتصال" } },
                                enabled = apiId.isNotBlank() && apiHash.isNotBlank(),
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("بدء تسجيل الدخول") }
                        }
                        if (!appApiConfigured && !BuildConfig.DEBUG) {
                            Text("إعدادات Telegram API غير مضافة لنسخة التطبيق بعد. لن تظهر هذه الخطوة للمستخدمين بعد ضبطها في إعدادات البناء.", color = Color(0xFFFFC56D))
                        }
                        Text("الحالة: " + statusLabel(status), color = Color(0xFFE9EDF5))
                        status.detail?.let { Text(it, color = Color(0xFFB8BECA)) }
                        if (status.state == TelegramUserSession.AuthState.WAITING_FOR_PHONE) {
                            OutlinedTextField(phone, { phone = it }, Modifier.fillMaxWidth(), label = { Text("رقم الهاتف بمفتاح الدولة") })
                            Button(onClick = { runCatching { session.submitPhone(phone.trim()) }.onFailure { message = it.message ?: "خطأ" } }, modifier = Modifier.fillMaxWidth()) { Text("إرسال كود تيليجرام") }
                        }
                        if (status.state == TelegramUserSession.AuthState.WAITING_FOR_CODE) {
                            OutlinedTextField(code, { code = it }, Modifier.fillMaxWidth(), label = { Text("كود تسجيل الدخول") })
                            Button(onClick = { runCatching { session.submitCode(code.trim()) }.onFailure { message = it.message ?: "خطأ" } }, modifier = Modifier.fillMaxWidth()) { Text("تأكيد الكود") }
                        }
                        if (status.state == TelegramUserSession.AuthState.WAITING_FOR_PASSWORD) {
                            OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("كلمة مرور التحقق بخطوتين") }, visualTransformation = PasswordVisualTransformation())
                            Button(onClick = { runCatching { session.submitPassword(password) }.onFailure { message = it.message ?: "خطأ" } }, modifier = Modifier.fillMaxWidth()) { Text("تأكيد كلمة المرور") }
                        }
                        if (status.state == TelegramUserSession.AuthState.READY) {
                            Text("تم تسجيل الدخول. جلسة تيليجرام محفوظة محليًا على جهازك.", color = Color(0xFF73D9A1))
                            Text(
                                if (ownerSetupFlow) "تم تأكيد حساب المالك. سيتم الرجوع تلقائيًا لإكمال إنشاء قناة التخزين."
                                else "يتم الآن ربط حسابك بقناة التخزين الخاصة لتشغيل حلقات كونان مباشرة.",
                                color = Color(0xFFB8BECA)
                            )
                            if (!ownerSetupFlow && joining) {
                                Text("جارٍ تأكيد الانضمام لقناة التخزين…", color = Color(0xFFFFC56D))
                            } else if (!ownerSetupFlow && !joinSucceeded && message.isNotBlank()) {
                                Button(onClick = { joinAttempt++ }, modifier = Modifier.fillMaxWidth()) {
                                    Text("إعادة محاولة ربط قناة التخزين")
                                }
                            }
                            if (!ownerSetupFlow) {
                                Button(onClick = { session.logout(); message = "تم تسجيل الخروج ومسح بيانات الاعتماد." }, modifier = Modifier.fillMaxWidth()) { Text("تسجيل الخروج") }
                            }
                        }
                        if (message.isNotBlank()) Text(message, color = Color(0xFFFFC56D))
                        Spacer(Modifier.height(8.dp))
                        Text("أنشئ API ID وAPI Hash من my.telegram.org بنفسك. لا ترسل بيانات الدخول لأي شخص.", color = Color(0xFF7D8797), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }

    private fun statusLabel(status: TelegramUserSession.Status): String = when (status.state) {
        TelegramUserSession.AuthState.STOPPED -> "غير مسجل"
        TelegramUserSession.AuthState.INITIALIZING -> "جارٍ الاتصال"
        TelegramUserSession.AuthState.WAITING_FOR_PHONE -> "في انتظار رقم الهاتف"
        TelegramUserSession.AuthState.WAITING_FOR_CODE -> "في انتظار كود التحقق"
        TelegramUserSession.AuthState.WAITING_FOR_PASSWORD -> "في انتظار كلمة مرور التحقق بخطوتين"
        TelegramUserSession.AuthState.READY -> "متصل"
        TelegramUserSession.AuthState.CLOSED -> "تم إغلاق الجلسة"
        TelegramUserSession.AuthState.FAILED -> "فشل الاتصال"
    }
}
