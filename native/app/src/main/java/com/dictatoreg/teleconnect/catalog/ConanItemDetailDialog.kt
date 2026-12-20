package com.dictatoreg.teleconnect.catalog

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.dictatoreg.teleconnect.player.PlayerActivity

private val DetailInk = Color(0xFF090D18)
private val DetailPanel = Color(0xFF121A2B)
private val DetailMuted = Color(0xFFA9B7CC)

/**
 * Full-screen episode detail. Qualities are supplied by the catalog/API layer;
 * no quality is fabricated locally. The player receives exactly one selected URI.
 */
@Composable
fun ConanItemDetailDialog(
    item: ConanCatalogItem,
    qualities: List<EpisodeQuality>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val video = item.kind.lowercase() in setOf("episode", "movie", "special", "ova", "video")
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = DetailInk) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { Text("رجوع", color = Color(0xFF8CB9FF)) }
                    Spacer(Modifier.weight(1f))
                    Text("تفاصيل المحتوى", color = DetailMuted, style = MaterialTheme.typography.labelMedium)
                }
                if (item.imageUrl.isNotBlank()) {
                    AsyncImage(
                        model = item.imageUrl,
                        contentDescription = item.title,
                        modifier = Modifier.fillMaxWidth().height(220.dp),
                        contentScale = ContentScale.Crop
                    )
                }
                Text(item.title, color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (item.subtitle.isNotBlank()) Text(item.subtitle, color = Color(0xFF8CB9FF))
                Text(item.description.ifBlank { "لا توجد تفاصيل إضافية لهذا العنصر حاليًا." }, color = DetailMuted)
                if (video) {
                    Surface(Modifier.fillMaxWidth(), color = DetailPanel) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            EpisodeQualitySelector(
                                qualities = qualities.filter { it.isPlayable },
                                onPlay = { quality ->
                                    val uri = quality.playbackUri ?: return@EpisodeQualitySelector
                                    context.startActivity(
                                        Intent(context, PlayerActivity::class.java)
                                            .putExtra(PlayerActivity.EXTRA_MEDIA_URI, uri)
                                    )
                                }
                            )
                            if (qualities.none { it.isPlayable }) {
                                Text(
                                    "لم تُفهرس أي جودة جاهزة للتشغيل لهذه الحلقة بعد.",
                                    color = DetailMuted,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
                Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("إغلاق التفاصيل") }
            }
        }
    }
}
