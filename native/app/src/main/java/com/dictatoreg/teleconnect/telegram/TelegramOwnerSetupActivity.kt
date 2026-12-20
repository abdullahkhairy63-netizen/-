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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

class TelegramOwnerSetupActivity : ComponentActivity() {
    private val session by lazy { TelegramSessionProvider.get(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(
                primary = Color(0xFFE53950),
                background = Color(0xFF090A0D),
                surface = Color(0xFF15171D)
            )) {
                var apiId by remember { mutableStateOf("") }
                var apiHash by remember { mutableStateOf("") }
                var phone by remember { mutableStateOf("") }
                var code by remember { mutableStateOf("") }
                var password by remember { mutableStateOf("") }
                var status by remember { mutableStateOf(session.status) }
                var workerUrl by remember { mutableStateOf("") }
                var ownerToken by remember { mutableStateOf("") }
                var importStatus by remember { mutableStateOf("") }
                var importing by remember { mutableStateOf(false) }
                val scope = rememberCoroutineScope()

                session.onStatusChanged = { next -> runOnUiThread { status = next } }
                Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF090A0D)) {
                    Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("تخزين تيليجرام الخاص", style = MaterialTheme.typography.headlineSmall, color = Color.White)
                        Text(
                            "اتصال حساب المالك يتم محليًا عبر TDLib. لا نرسل جلسة تيليجرام أو كود الدخول إلى Cloudflare.",
                            color = Color(0xFFB5B8C2)
                        )
                        OutlinedTextField(apiId, { apiId = it.filter(Char::isDigit) }, Modifier.fillMaxWidth(), label = { Text("Telegram API ID") }, singleLine = true)
                        OutlinedTextField(apiHash, { apiHash = it }, Modifier.fillMaxWidth(), label = { Text("Telegram API Hash") }, singleLine = true)
                        Button(
                            onClick = { runCatching { session.start(apiId.toInt(), apiHash.trim()) }.onFailure { status = TelegramOwnerSession.Status(TelegramOwnerSession.AuthState.FAILED, it.message) } },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = apiId.isNotBlank() && apiHash.isNotBlank()
                        ) { Text("اتصال تيليجرام") }

                        Text("الحالة: " + statusLabel(status), color = Color(0xFFE8EAF0))
                        status.detail?.let { Text(it, color = Color(0xFFB5B8C2)) }

                        if (status.state == TelegramOwnerSession.AuthState.WAITING_FOR_PHONE) {
                            OutlinedTextField(phone, { phone = it }, Modifier.fillMaxWidth(), label = { Text("رقم الهاتف مع مفتاح الدولة") })
                            Button(onClick = { runCatching { session.submitPhone(phone.trim()) }.onFailure { status = TelegramOwnerSession.Status(TelegramOwnerSession.AuthState.FAILED, it.message) } }, modifier = Modifier.fillMaxWidth()) { Text("إرسال كود الدخول") }
                        }
                        if (status.state == TelegramOwnerSession.AuthState.WAITING_FOR_CODE) {
                            OutlinedTextField(code, { code = it }, Modifier.fillMaxWidth(), label = { Text("كود تيليجرام") })
                            Button(onClick = { runCatching { session.submitCode(code.trim()) }.onFailure { status = TelegramOwnerSession.Status(TelegramOwnerSession.AuthState.FAILED, it.message) } }, modifier = Modifier.fillMaxWidth()) { Text("تأكيد الكود") }
                        }
                        if (status.state == TelegramOwnerSession.AuthState.WAITING_FOR_PASSWORD) {
                            OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("كلمة مرور التحقق بخطوتين") })
                            Button(onClick = { runCatching { session.submitPassword(password) }.onFailure { status = TelegramOwnerSession.Status(TelegramOwnerSession.AuthState.FAILED, it.message) } }, modifier = Modifier.fillMaxWidth()) { Text("تأكيد كلمة المرور") }
                        }
                        if (status.state == TelegramOwnerSession.AuthState.READY) {
                            Text("تم الاتصال. جلسة المالك محفوظة محليًا على هذا الجهاز.", color = Color(0xFF79D9A4))
                            Button(onClick = { session.logout() }, modifier = Modifier.fillMaxWidth()) { Text("تسجيل الخروج من تيليجرام") }
                            Spacer(Modifier.height(8.dp))
                            Text("فهرسة مكتبة تيليجرام المشتركة", color = Color.White, style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(workerUrl, { workerUrl = it.trim() }, Modifier.fillMaxWidth(), label = { Text("رابط Cloudflare Worker") }, singleLine = true)
                            OutlinedTextField(ownerToken, { ownerToken = it }, Modifier.fillMaxWidth(), label = { Text("جلسة دخول المالك للـ Worker") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                            Button(
                                onClick = {
                                    importing = true
                                    importStatus = "جارٍ التحقق من الملفات داخل قناة تيليجرام…"
                                    scope.launch {
                                        val result = runCatching {
                                            ApprovedMediaIndexCoordinator(session).indexApproved(workerUrl, ownerToken)
                                        }
                                        importStatus = result.fold(
                                            onSuccess = { "تم فهرسة " + it.size + " ملف/جودة من القناة، بدون تنزيل نسخة كاملة على الجهاز." },
                                            onFailure = { "فشلت المزامنة: " + (it.message ?: "خطأ غير معروف") }
                                        )
                                        importing = false
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !importing && workerUrl.startsWith("https://") && ownerToken.isNotBlank()
                            ) { Text(if (importing) "جارٍ الاستيراد…" else "فهرسة الملفات المعتمدة") }
                            if (importStatus.isNotBlank()) Text(importStatus, color = Color(0xFFB5B8C2))
                            Text("جلسة Worker بصلاحية المالك فقط، ولا تُحفظ في التطبيق.", color = Color(0xFF777D8B))
                            Button(
                                onClick = {
                                    importing = true
                                    scope.launch {
                                        val result = runCatching {
                                            val relayTicket = OwnerStreamRelayTicketClient().issue(workerUrl, ownerToken.trim())
                                            TelegramCredentialsStore(this@TelegramOwnerSetupActivity).saveRelayCredentials(
                                                TelegramCredentialsStore.RelayCredentials(workerUrl.trimEnd('/'), relayTicket)
                                            )
                                            val intent = android.content.Intent(this@TelegramOwnerSetupActivity, OwnerStreamRelayService::class.java)
                                            if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
                                        }
                                        importStatus = result.fold(
                                            onSuccess = { "تم تشغيل خدمة المكتبة. رمز البث مشفر ومخصص للبث فقط، وصلاحيته 30 يومًا." },
                                            onFailure = { "تعذر تشغيل خدمة البث: " + (it.message ?: "خطأ") }
                                        )
                                        importing = false
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !importing && workerUrl.startsWith("https://") && ownerToken.isNotBlank()
                            ) { Text("تشغيل خدمة المكتبة المشتركة") }
                            Button(
                                onClick = {
                                    stopService(android.content.Intent(this@TelegramOwnerSetupActivity, OwnerStreamRelayService::class.java))
                                    TelegramCredentialsStore(this@TelegramOwnerSetupActivity).clearRelayCredentials()
                                    importStatus = "تم إيقاف خدمة البث ومسح رمز الربط المحفوظ."
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("إيقاف خدمة المكتبة") }

                        }
                        Spacer(Modifier.height(12.dp))
                        Text("ملاحظة: احصل على API ID و API Hash من my.telegram.org. لا ترسلهم في المحادثة ولا تضعهم في GitHub.", color = Color(0xFF777D8B))
                    }
                }
            }
        }
        session.startSavedSession()
    }

    private fun statusLabel(status: TelegramOwnerSession.Status): String = when (status.state) {
        TelegramOwnerSession.AuthState.STOPPED -> "غير متصل"
        TelegramOwnerSession.AuthState.INITIALIZING -> "جارٍ التهيئة"
        TelegramOwnerSession.AuthState.WAITING_FOR_PHONE -> "في انتظار رقم الهاتف"
        TelegramOwnerSession.AuthState.WAITING_FOR_CODE -> "في انتظار كود الدخول"
        TelegramOwnerSession.AuthState.WAITING_FOR_PASSWORD -> "في انتظار كلمة مرور التحقق بخطوتين"
        TelegramOwnerSession.AuthState.READY -> "متصل"
        TelegramOwnerSession.AuthState.CLOSED -> "تم إغلاق الجلسة"
        TelegramOwnerSession.AuthState.FAILED -> "حدث خطأ"
    }
}
