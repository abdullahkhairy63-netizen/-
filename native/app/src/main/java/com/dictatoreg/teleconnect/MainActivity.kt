package com.dictatoreg.teleconnect

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class ConanSection(val title: String, val subtitle: String, val symbol: String)

private val conanSections = listOf(
    ConanSection("الحلقات", "شاهد حلقات المحقق كونان", "▶"),
    ConanSection("المانجا", "الفصول والمجلدات", "▤"),
    ConanSection("الأخبار", "آخر الأخبار والمنشورات", "◉"),
    ConanSection("الحلقات الخاصة", "الأفلام والأوفا والحلقات الخاصة", "✦")
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFE53950),
                    background = Color(0xFF090A0D),
                    surface = Color(0xFF15171D)
                )
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    ConanAppShell()
                }
            }
        }
    }
}

@Composable
private fun ConanAppShell() {
    var selectedSection by remember { mutableStateOf<String?>(null) }
    var showSettings by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF090A0D))
            .padding(horizontal = 18.dp, vertical = 16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "كونان المتحري الصغير",
                    color = Color.White,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "عالم كونان بين إيديك",
                    color = Color(0xFFB5B8C2),
                    fontSize = 12.sp
                )
            }
            OutlinedButton(onClick = {
                showSettings = true
                selectedSection = null
            }) {
                Text("الإعدادات")
            }
        }

        Spacer(Modifier.height(22.dp))

        when {
            showSettings -> SettingsPage(
                onBack = { showSettings = false }
            )
            selectedSection != null -> SectionPage(
                title = selectedSection.orEmpty(),
                onBack = { selectedSection = null }
            )
            else -> HomePage(onSelect = { selectedSection = it })
        }
    }
}

@Composable
private fun HomePage(onSelect: (String) -> Unit) {
    Text(
        "اكتشف عالم المحقق كونان",
        color = Color.White,
        fontSize = 19.sp,
        fontWeight = FontWeight.Bold
    )
    Spacer(Modifier.height(6.dp))
    Text(
        "الحلقات والمانجا والأخبار وكل جديد في مكان واحد.",
        color = Color(0xFFB5B8C2),
        fontSize = 13.sp
    )
    Spacer(Modifier.height(18.dp))

    conanSections.forEach { section ->
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp)
                .clickable { onSelect(section.title) },
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF171A21))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    section.symbol,
                    color = Color(0xFFE53950),
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(section.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(section.subtitle, color = Color(0xFFB5B8C2), fontSize = 12.sp)
                }
                Text("‹", color = Color(0xFFB5B8C2), fontSize = 25.sp)
            }
        }
    }
}

@Composable
private fun SectionPage(title: String, onBack: () -> Unit) {
    OutlinedButton(onClick = onBack) { Text("رجوع") }
    Spacer(Modifier.height(16.dp))
    Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(10.dp))
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF171A21))
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("المكتبة", color = Color.White, fontWeight = FontWeight.SemiBold)
            Text(
                "سيتم عرض المحتوى المنشور والمتاح من المكتبة المركزية هنا.",
                color = Color(0xFFB5B8C2),
                fontSize = 13.sp
            )
        }
    }
}

@Composable
private fun SettingsPage(onBack: () -> Unit) {
    OutlinedButton(onClick = onBack) { Text("رجوع") }
    Spacer(Modifier.height(16.dp))
    Text("الإعدادات", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(12.dp))
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF171A21))
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("إدارة المنصة", color = Color.White, fontWeight = FontWeight.Bold)
            Text(
                "دخول المالك وإعداد الحساب المركزي سيظهران هنا بعد إضافة تحقق المالك لمرة واحدة. لا يوجد تسجيل مالك عام.",
                color = Color(0xFFB5B8C2),
                fontSize = 13.sp
            )
            Button(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth()) {
                Text("دخول المالك — قيد التجهيز")
            }
        }
    }
}
