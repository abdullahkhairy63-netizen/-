package com.dictatoreg.teleconnect

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dictatoreg.teleconnect.player.PlayerActivity
import com.dictatoreg.teleconnect.telegram.TelegramOwnerSetupActivity

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xFFE53950),
                background = Color(0xFF090A0D),
                surface = Color(0xFF15171D)
            )) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    TeleConnectShell(onOpenPlayer = ::openPlayer, onTelegramSetup = { startActivity(Intent(this, TelegramOwnerSetupActivity::class.java)) })
                }
            }
        }
    }

    private fun openPlayer(raw: String) {
        val uri = runCatching { Uri.parse(raw.trim()) }.getOrNull()
        val supported = setOf("https", "http", "rtsp", "rtmp", "content", "file", "smb", "ftp")
        if (uri == null || uri.scheme?.lowercase() !in supported) {
            Toast.makeText(this, "أدخل رابط وسائط صالحًا أو URI محليًا", Toast.LENGTH_SHORT).show()
            return
        }
        startActivity(Intent(this, PlayerActivity::class.java).putExtra(
            PlayerActivity.EXTRA_MEDIA_URI,
            uri.toString()
        ))
    }
}

@androidx.compose.runtime.Composable
private fun TeleConnectShell(onOpenPlayer: (String) -> Unit, onTelegramSetup: () -> Unit) {
    var mediaUri by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF090A0D))
            .verticalScroll(rememberScrollState())
            .padding(22.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "TELECONNECT",
            color = Color(0xFFE53950),
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.sp
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "مكتبتك. مشغلك. مساحتك.",
            color = Color.White,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "منصة مشاهدة مستقلة قيد البناء، بمشغل VLC مدمج داخل التطبيق.",
            color = Color(0xFFB5B8C2),
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(28.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF15171D), RoundedCornerShape(18.dp))
                .padding(16.dp)
        ) {
            Text("اختبار المشغل", color = Color.White, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(
                "أدخل رابط فيديو مباشر HTTPS أو مصدرًا محليًا لفتح المشغل الداخلي.",
                color = Color(0xFFB5B8C2),
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = mediaUri,
                onValueChange = { mediaUri = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Media URL / URI") },
                singleLine = true
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { onOpenPlayer(mediaUri) },
                modifier = Modifier.fillMaxWidth(),
                enabled = mediaUri.isNotBlank()
            ) {
                Text("فتح المشغل")
            }
        }
        Button(onClick = onTelegramSetup, modifier = Modifier.fillMaxWidth()) { Text("إعداد تخزين تيليجرام") }
        Spacer(Modifier.height(20.dp))
        Text(
            text = "هذه نسخة تطوير أولية. دعم الصيغ والجودات والترجمة سيُقاس باختبارات فعلية قبل إعلان التوافق.",
            color = Color(0xFF777D8B),
            style = MaterialTheme.typography.bodySmall
        )
    }
}
