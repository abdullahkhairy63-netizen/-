package com.dictatoreg.teleconnect

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.dictatoreg.teleconnect.catalog.ConanCatalogData
import com.dictatoreg.teleconnect.catalog.ConanCatalogItem
import com.dictatoreg.teleconnect.catalog.ConanCatalogRepository
import com.dictatoreg.teleconnect.catalog.ConanItemDetailDialog
import com.dictatoreg.teleconnect.catalog.PublicCatalogClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val Ink = Color(0xFF090D18)
private val Panel = Color(0xFF121A2B)
private val Raised = Color(0xFF1A2942)
private val Blue = Color(0xFF8CB9FF)
private val Red = Color(0xFFE14A5A)
private val Muted = Color(0xFFA9B7CC)

private data class ConanSection(val title: String, val subtitle: String, val key: String, val glyph: String)
private val sections = listOf(
    ConanSection("الحلقات", "المواسم والقضايا", "episodes", "▶"),
    ConanSection("الأفلام", "الأعمال السينمائية", "movies", "▣"),
    ConanSection("OVA و Specials", "الحلقات والأعمال الخاصة", "specials", "✦"),
    ConanSection("المانجا", "المجلدات والفصول", "manga", "▤"),
    ConanSection("الشخصيات", "دليل شخصيات كونان", "characters", "♙"),
    ConanSection("المسابقات", "اختبر معلوماتك", "trivia", "؟"),
    ConanSection("آخر الأخبار", "المستجدات والمنشورات", "news", "◉")
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Red, secondary = Blue, background = Ink, surface = Panel)) {
                Surface(Modifier.fillMaxSize(), color = Ink) { ConanApp() }
            }
        }
    }
}

@Composable
private fun ConanApp() {
    val context = LocalContext.current
    var catalog by remember { mutableStateOf<ConanCatalogData?>(null) }
    var loadError by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf("home") }
    var section by remember { mutableStateOf<ConanSection?>(null) }
    var query by remember { mutableStateOf("") }
    var favorites by remember { mutableStateOf(setOf<String>()) }
    var selected by remember { mutableStateOf<ConanCatalogItem?>(null) }
    var selectedQualities by remember { mutableStateOf(emptyList<com.dictatoreg.teleconnect.catalog.EpisodeQuality>()) }
    var qualityMessage by remember { mutableStateOf<String?>(null) }
    var loadingQualities by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val result = withContext(Dispatchers.IO) { runCatching { ConanCatalogRepository.load(context) } }
        catalog = result.getOrNull()
        loadError = result.isFailure
    }

    LaunchedEffect(selected?.id) {
        val item = selected
        selectedQualities = emptyList()
        qualityMessage = null
        if (item != null && item.kind.lowercase() in setOf("episode", "movie", "special", "ova", "video")) {
            val baseUrl = BuildConfig.TELECONNECT_API_BASE_URL
            if (baseUrl.isBlank()) {
                qualityMessage = "فهرس المكتبة المركزية غير مربوط في إعدادات نسخة التطوير."
            } else {
                loadingQualities = true
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        PublicCatalogClient().fetchQualities(
                            baseUrl = baseUrl,
                            parentSlug = item.remoteSlug,
                            entryNumber = item.entryNumber,
                            standalone = item.kind.lowercase() == "movie"
                        )
                    }
                }
                result.onSuccess {
                    selectedQualities = it.qualities
                    qualityMessage = it.message
                }.onFailure {
                    qualityMessage = "تعذر جلب الجودات من المكتبة المركزية: ${it.message ?: "خطأ اتصال"}"
                }
                loadingQualities = false
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Ink)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("المتحري الصغير", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Black)
                Text("DETECTIVE CONAN  /  DIGITAL ARCHIVE", color = Muted, fontSize = 9.sp, letterSpacing = 1.sp)
            }
            Text("D.", color = Red, fontSize = 26.sp, fontWeight = FontWeight.Black)
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                section != null -> SectionScreen(
                    section = section!!, catalog = catalog, favorites = favorites,
                    onToggleFavorite = { id -> favorites = if (id in favorites) favorites - id else favorites + id },
                    onOpenItem = { selected = it }, onBack = { section = null }
                )
                tab == "home" -> HomeScreen(catalog, loadError, { section = it })
                tab == "search" -> SearchScreen(catalog, query, { query = it }, { selected = it })
                tab == "favorites" -> FavoritesScreen(catalog, favorites, { selected = it })
                else -> SettingsScreen()
            }
        }
        BottomNavigation(tab) { tab = it; section = null }
    }

    selected?.let { item ->
        ConanItemDetailDialog(
            item = item,
            // Until the public shared-library endpoint is connected, expose no fabricated qualities.
            qualities = selectedQualities,
            qualityMessage = if (loadingQualities) "جاري تحميل الجودات المتاحة…" else qualityMessage,
            onDismiss = { selected = null }
        )
    }
}

@Composable
private fun HomeScreen(catalog: ConanCatalogData?, loadError: Boolean, onOpen: (ConanSection) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = Raised)) {
                Column(Modifier.fillMaxWidth().padding(20.dp)) {
                    Text("THE CASE BEGINS", color = Blue, fontSize = 10.sp, letterSpacing = 2.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("كل لغز له حكاية…", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(5.dp))
                    Text("تابع قضايا المحقق كونان، واكتشف الشخصيات والأفلام والمانجا في تجربة واحدة.", color = Muted, fontSize = 13.sp)
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onOpen(sections[0]) }) { Text("تصفح الحلقات") }
                        OutlinedButton(onClick = { onOpen(sections[1]) }) { Text("الأفلام") }
                    }
                }
            }
        }
        item { SectionHeading("مكتبة كونان", "الأقسام الموجودة في التطبيق السابق") }
        items(sections.chunked(2)) { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { item -> SectionTile(item, Modifier.weight(1f)) { onOpen(item) } }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        item { SectionHeading("من عالم كونان", "الشخصيات والمعلومات المرجعية") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                MetricTile("الشخصيات", catalog?.characters?.size, Modifier.weight(1f))
                MetricTile("أسئلة المسابقة", catalog?.trivia?.size, Modifier.weight(1f))
                MetricTile("فصول المانجا", catalog?.manga?.size, Modifier.weight(1f))
            }
        }
        item {
            when {
                loadError -> Text("تعذر تحميل الفهرس المحلي.", color = Muted)
                catalog == null -> CircularProgressIndicator(color = Blue)
                else -> Text("الفهرس المرجعي جاهز — البيانات المستوردة محدودة وليست الأرشيف الكامل.", color = Muted, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun SectionTile(section: ConanSection, modifier: Modifier, onClick: () -> Unit) {
    Card(
        modifier = modifier.height(112.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(17.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Column(Modifier.fillMaxSize().padding(13.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(section.glyph, color = Blue, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Column {
                Text(section.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(section.subtitle, color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun MetricTile(label: String, value: Int?, modifier: Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.fillMaxWidth().padding(11.dp)) {
            Text(value?.toString() ?: "—", color = Blue, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text(label, color = Muted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun SectionScreen(
    section: ConanSection, catalog: ConanCatalogData?, favorites: Set<String>,
    onToggleFavorite: (String) -> Unit, onOpenItem: (ConanCatalogItem) -> Unit, onBack: () -> Unit
) {
    val rows = when (section.key) {
        "episodes" -> catalog?.episodes.orEmpty()
        "movies" -> catalog?.movies.orEmpty()
        "specials" -> catalog?.specials.orEmpty()
        "characters" -> catalog?.characters.orEmpty()
        "manga" -> catalog?.manga.orEmpty()
        "trivia" -> catalog?.trivia.orEmpty()
        else -> catalog?.news.orEmpty()
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onBack) { Text("رجوع") }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(section.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                Text("المحتوى المرجعي", color = Muted, fontSize = 10.sp)
            }
        }
        when {
            catalog == null -> EmptyMessage("جاري تجهيز مكتبة المحتوى…")
            rows.isEmpty() -> EmptyMessage(if (section.key == "news") "لا توجد أخبار منشورة بعد. ستظهر هنا منشورات الإدارة بعد اعتمادها." else "لا توجد عناصر متاحة في هذا القسم حاليًا.")
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(rows, key = { it.id }) { item ->
                    CatalogRow(item, item.id in favorites, { onToggleFavorite(item.id) }) { onOpenItem(item) }
                }
            }
        }
    }
}

@Composable
private fun CatalogRow(item: ConanCatalogItem, favorite: Boolean, onFavorite: () -> Unit, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(15.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Row(Modifier.fillMaxWidth().padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
            if (item.imageUrl.isNotBlank()) {
                AsyncImage(
                    model = item.imageUrl, contentDescription = item.title,
                    modifier = Modifier.size(width = 72.dp, height = 86.dp),
                    contentScale = ContentScale.Crop
                )
            } else {
                Surface(Modifier.size(width = 72.dp, height = 86.dp), color = Raised, shape = RoundedCornerShape(10.dp)) {
                    Box(contentAlignment = Alignment.Center) { Text("DC", color = Blue, fontWeight = FontWeight.Black) }
                }
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(item.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (item.subtitle.isNotBlank()) Text(item.subtitle, color = Blue, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (item.description.isNotBlank()) Text(item.description, color = Muted, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = onFavorite) { Text(if (favorite) "♥" else "♡", color = if (favorite) Red else Muted) }
        }
    }
}

@Composable
private fun SearchScreen(catalog: ConanCatalogData?, query: String, onQuery: (String) -> Unit, onOpen: (ConanCatalogItem) -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text("البحث", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        OutlinedTextField(query, onQuery, Modifier.fillMaxWidth().padding(vertical = 9.dp), label = { Text("حلقة أو فيلم أو شخصية أو مانجا") }, singleLine = true)
        val all = catalog?.let { it.episodes + it.movies + it.specials + it.characters + it.manga + it.trivia + it.news }.orEmpty()
        val results = if (query.isBlank()) emptyList() else all.filter {
            it.title.contains(query, true) || it.description.contains(query, true)
        }.take(40)
        if (query.isBlank()) EmptyMessage("اكتب ما تريد البحث عنه.")
        else if (results.isEmpty()) EmptyMessage("لا توجد نتائج مطابقة.")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(results, key = { it.id }) { CatalogRow(it, false, {}) { onOpen(it) } }
        }
    }
}

@Composable
private fun FavoritesScreen(catalog: ConanCatalogData?, ids: Set<String>, onOpen: (ConanCatalogItem) -> Unit) {
    val all = catalog?.let { it.episodes + it.movies + it.specials + it.characters + it.manga + it.trivia + it.news }.orEmpty()
    val saved = all.filter { it.id in ids }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text("المفضلة", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        if (saved.isEmpty()) EmptyMessage("العناصر التي تضيفها للمفضلة ستظهر هنا.")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(saved, key = { it.id }) { CatalogRow(it, true, {}) { onOpen(it) } }
        }
    }
}

@Composable
private fun SettingsScreen() {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("الإعدادات", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text("إعدادات المستخدم", color = Color.White, fontWeight = FontWeight.Bold)
                Text("تفضيلات المظهر والإشعارات وسجل المشاهدة ستُستكمل ضمن إعدادات النسخة النهائية.", color = Muted, fontSize = 12.sp)
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("إدارة المنصة", color = Color.White, fontWeight = FontWeight.Bold)
                Text("منطقة المالك محمية وليست تسجيلًا عامًا. المالك وحده يربط الحساب المركزي ويعيّن المدير.", color = Muted, fontSize = 12.sp)
                Button(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth()) { Text("دخول المالك — قيد التجهيز") }
            }
        }
    }
}

@Composable
private fun EmptyMessage(message: String) {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(message, color = Muted, fontSize = 13.sp)
    }
}

@Composable
private fun BottomNavigation(current: String, onSelect: (String) -> Unit) {
    Surface(color = Panel, shadowElevation = 8.dp) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf("home" to "الرئيسية", "favorites" to "المفضلة", "search" to "بحث", "settings" to "الإعدادات").forEach { (key, label) ->
                Column(
                    Modifier.clickable { onSelect(key) }.padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(label, color = if (current == key) Blue else Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    if (current == key) {
                        Spacer(Modifier.height(3.dp))
                        Surface(Modifier.width(18.dp).height(2.dp), color = Red, shape = RoundedCornerShape(2.dp)) {}
                    }
                }
            }
        }
    }
}
