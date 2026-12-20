package com.dictatoreg.teleconnect

import android.os.Bundle
import android.content.Intent
import com.dictatoreg.teleconnect.telegram.TelegramAccountLoginActivity
import com.dictatoreg.teleconnect.telegram.TelegramUserSession
import com.dictatoreg.teleconnect.telegram.TelegramSessionProvider
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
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

// Dictator visual language: warm paper, ink, deep blue and restrained brass.
private val Ink = Color(0xFFF5F3EE)
private val Panel = Color(0xFFFFFEFA)
private val Raised = Color(0xFFE7EBF2)
private val Blue = Color(0xFF263F73)
private val Red = Color(0xFFA17C43)
private val Muted = Color(0xFF73757A)
private val Hairline = Color(0xFFDDDAD2)
private val InkText = Color(0xFF17191D)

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
    private var resumeCounter by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Blue, secondary = Red, background = Ink, surface = Panel)) {
                Surface(Modifier.fillMaxSize(), color = Ink) { ConanApp(resumeCounter) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeCounter++
    }
}

@Composable
private fun ConanApp(resumeCounter: Int) {
    val context = LocalContext.current
    var setupLoading by remember { mutableStateOf(true) }
    var ownerInitialized by remember { mutableStateOf<Boolean?>(null) }
    var ownerSetupAvailable by remember { mutableStateOf(false) }
    var setupError by remember { mutableStateOf<String?>(null) }
    var setupRetry by remember { mutableIntStateOf(0) }
    var entryChoiceDismissed by remember { mutableStateOf(false) }

    LaunchedEffect(resumeCounter, setupRetry) {
        setupLoading = true
        setupError = null
        try {
            val baseUrl = BuildConfig.TELECONNECT_API_BASE_URL.trimEnd('/')
            require(baseUrl.startsWith("https://")) { "عنوان خادم المنصة غير مضبوط في نسخة التطبيق." }
            val status = withContext(Dispatchers.IO) {
                val connection = (java.net.URL("$baseUrl/v1/setup/status").openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 12_000
                    readTimeout = 20_000
                    setRequestProperty("Accept", "application/json")
                }
                try {
                    val code = connection.responseCode
                    val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                        ?.bufferedReader()?.use { it.readText() }.orEmpty()
                    check(code in 200..299) { "تعذر فحص حالة المنصة (HTTP $code)." }
                    org.json.JSONObject(body)
                } finally {
                    connection.disconnect()
                }
            }
            ownerInitialized = status.optBoolean("owner_initialized", false)
            ownerSetupAvailable = status.optBoolean("owner_setup_available", false)
            if (ownerInitialized == true) {
                context.getSharedPreferences("conan_platform_state", android.content.Context.MODE_PRIVATE)
                    .edit().putBoolean("owner_initialized", true).apply()
            }
        } catch (error: Exception) {
            val cachedOwner = context.getSharedPreferences("conan_platform_state", android.content.Context.MODE_PRIVATE)
                .getBoolean("owner_initialized", false)
            if (cachedOwner) ownerInitialized = true
            else {
                ownerInitialized = null
                setupError = error.message ?: "تعذر الاتصال بخادم المنصة."
            }
        } finally {
            setupLoading = false
        }
    }
    var catalog by remember { mutableStateOf<ConanCatalogData?>(null) }
    var loadError by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf("home") }
    var section by remember { mutableStateOf<ConanSection?>(null) }
    var query by remember { mutableStateOf("") }
    val userPreferences = remember { context.getSharedPreferences("conan_user_data", android.content.Context.MODE_PRIVATE) }
    var favorites by remember {
        mutableStateOf(userPreferences.getStringSet("favorites", emptySet())?.toSet() ?: emptySet())
    }
    fun toggleFavorite(id: String) {
        val updated = if (id in favorites) favorites - id else favorites + id
        favorites = updated
        userPreferences.edit().putStringSet("favorites", updated).apply()
    }
    var selected by remember { mutableStateOf<ConanCatalogItem?>(null) }
    var selectedQualities by remember { mutableStateOf(emptyList<com.dictatoreg.teleconnect.catalog.EpisodeQuality>()) }
    var qualityMessage by remember { mutableStateOf<String?>(null) }
    var loadingQualities by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val result = withContext(Dispatchers.IO) { runCatching { ConanCatalogRepository.load(context) } }
        val localCatalog = result.getOrNull()
        loadError = result.isFailure
        if (localCatalog != null) {
            val baseUrl = BuildConfig.TELECONNECT_API_BASE_URL
            val remoteEpisodes = if (baseUrl.startsWith("https://")) {
                withContext(Dispatchers.IO) { runCatching { PublicCatalogClient().fetchApprovedEpisodes(baseUrl) }.getOrDefault(emptyList()) }
            } else emptyList()
            val remoteNews = if (baseUrl.startsWith("https://")) {
                withContext(Dispatchers.IO) { runCatching { PublicCatalogClient().fetchNews(baseUrl) }.getOrDefault(emptyList()) }
            } else emptyList()
            catalog = localCatalog.copy(episodes = remoteEpisodes, news = remoteNews)
        } else {
            catalog = null
        }
    }

    LaunchedEffect(section?.key, catalog != null) {
        if (section?.key == "news" && catalog != null) {
            val baseUrl = BuildConfig.TELECONNECT_API_BASE_URL
            if (baseUrl.startsWith("https://")) {
                val remoteNews = withContext(Dispatchers.IO) {
                    runCatching { PublicCatalogClient().fetchNews(baseUrl) }.getOrDefault(emptyList())
                }
                if (remoteNews.isNotEmpty()) catalog = catalog?.copy(news = remoteNews)
            }
        }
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

    if (setupLoading) {
        FirstLaunchStatusScreen("جارٍ التحقق من تأسيس المنصة…")
        return
    }
    if (ownerInitialized == null) {
        FirstLaunchErrorScreen(setupError ?: "تعذر فحص حالة المنصة.", onRetry = { setupRetry++ })
        return
    }
    if (ownerInitialized == false) {
        if (ownerSetupAvailable) {
            FirstOwnerWelcomeScreen(
                onStartSetup = { context.startActivity(Intent(context, OwnerSetupActivity::class.java)) },
                onRetry = { setupRetry++ }
            )
        } else {
            FirstLaunchErrorScreen(
                "المنصة لسه مش جاهزة للتأسيس. لازم ربط Cloudflare وقاعدة البيانات وتوكن البوت ورمز التأسيس الأول.",
                onRetry = { setupRetry++ }
            )
        }
        return
    }
    if (!entryChoiceDismissed) {
        EntryChoiceScreen(
            onViewer = { entryChoiceDismissed = true },
            onStaff = {
                entryChoiceDismissed = true
                context.startActivity(Intent(context, StaffManagementActivity::class.java))
            }
        )
        return
    }

    Column(Modifier.fillMaxSize().background(Ink)) {
        Row(
            Modifier.fillMaxWidth().background(Panel).padding(horizontal = 20.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("DICTATOR  /  ORIGINALS", color = Red, fontSize = 9.sp, letterSpacing = 1.7.sp, fontWeight = FontWeight.Bold)
                Text("المتحري الصغير", color = InkText, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
            }
            Box(Modifier.size(42.dp).clip(CircleShape).background(Blue), contentAlignment = Alignment.Center) {
                Text("D.", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Black)
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                section != null -> SectionScreen(
                    section = section!!, catalog = catalog, favorites = favorites,
                    onToggleFavorite = { id -> toggleFavorite(id) },
                    onOpenItem = { selected = it }, onBack = { section = null }
                )
                tab == "home" -> HomeScreen(catalog, loadError, { section = it })
                tab == "search" -> SearchScreen(catalog, query, { query = it }, { selected = it })
                tab == "favorites" -> FavoritesScreen(catalog, favorites, { id -> toggleFavorite(id) }, { selected = it })
                else -> SettingsScreen(
                    onTelegramLogin = { context.startActivity(Intent(context, TelegramAccountLoginActivity::class.java)) },
                    onStaffAccess = { context.startActivity(Intent(context, StaffManagementActivity::class.java)) }
                )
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
private fun FirstLaunchStatusScreen(message: String) {
    Box(Modifier.fillMaxSize().background(Ink).padding(28.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            CircularProgressIndicator(color = Blue)
            Text(message, color = InkText, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun FirstLaunchErrorScreen(message: String, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Ink).padding(24.dp), contentAlignment = Alignment.Center) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("تعذر تجهيز المنصة", color = InkText, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(message, color = Muted, fontSize = 14.sp)
            Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Text("إعادة المحاولة") }
        }
    }
}

@Composable
private fun FirstOwnerWelcomeScreen(onStartSetup: () -> Unit, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Ink).padding(24.dp), contentAlignment = Alignment.Center) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("مرحبًا بك في المتحري الصغير", color = InkText, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            Text("دي أول مرة يتم فيها تشغيل المنصة. لازم المالك يؤسس الحساب ويربط قناة التخزين الخاصة والبوت مرة واحدة قبل فتح المشاهدة.", color = Muted, fontSize = 14.sp)
            Button(onClick = onStartSetup, modifier = Modifier.fillMaxWidth()) { Text("بدء تأسيس المالك") }
            TextButton(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Text("تحديث حالة التأسيس") }
        }
    }
}

@Composable
private fun EntryChoiceScreen(onViewer: () -> Unit, onStaff: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Ink).padding(24.dp), contentAlignment = Alignment.Center) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("اختار طريقة الدخول", color = InkText, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
            Text("تقدر تتصفح وتشاهد كمستخدم عادي، أو تدخل إلى لوحة الإدارة بحسابك المعتمد.", color = Muted, fontSize = 14.sp)
            Button(onClick = onViewer, modifier = Modifier.fillMaxWidth()) { Text("المشاهدة كمستخدم عادي") }
            OutlinedButton(onClick = onStaff, modifier = Modifier.fillMaxWidth()) { Text("دخول الإدارة / طلب انضمام") }
        }
    }
}

@Composable
private fun HomeScreen(catalog: ConanCatalogData?, loadError: Boolean, onOpen: (ConanSection) -> Unit) {
    val heroImage = catalog?.episodes?.firstOrNull { it.imageUrl.isNotBlank() }?.imageUrl.orEmpty()
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(Ink),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        item {
            Box(
                Modifier.fillMaxWidth().height(340.dp).clip(RoundedCornerShape(5.dp)).background(Blue)
            ) {
                if (heroImage.isNotBlank()) {
                    AsyncImage(model = heroImage, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x22000000), Color(0xEE101A2B)))))
                Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(23.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("THE CASE FILES  /  001", color = Color(0xFFE4C99B), fontSize = 9.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
                    Text("كل قضية تبدأ\nبسؤال.", color = Color.White, fontSize = 34.sp, lineHeight = 42.sp, fontWeight = FontWeight.ExtraBold)
                    Text("عالم المحقق كونان — الحلقات، الأفلام، والشخصيات في مكان واحد.", color = Color(0xFFE5E8EF), fontSize = 12.sp, lineHeight = 20.sp)
                    Button(
                        onClick = { onOpen(sections[0]) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFA17C43), contentColor = Color.White),
                        shape = RoundedCornerShape(3.dp),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)
                    ) { Text("اكتشف الحلقات", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                }
                Text("DICTATOR ORIGINAL", Modifier.align(Alignment.TopStart).padding(17.dp), color = Color.White, fontSize = 9.sp, letterSpacing = 1.7.sp, fontWeight = FontWeight.Bold)
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("استكشف الأرشيف", color = InkText, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                    Text("اختر القسم اللي عايز تبدأ منه", color = Muted, fontSize = 12.sp)
                }
                Text("COLLECTION  /  07", color = Red, fontSize = 9.sp, letterSpacing = 1.sp)
            }
        }
        items(sections.chunked(2)) { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { item ->
                    val image = when (item.key) {
                        "episodes" -> catalog?.episodes?.firstOrNull { it.imageUrl.isNotBlank() }?.imageUrl
                        "movies" -> catalog?.movies?.firstOrNull { it.imageUrl.isNotBlank() }?.imageUrl
                        "specials" -> catalog?.specials?.firstOrNull { it.imageUrl.isNotBlank() }?.imageUrl
                        "characters" -> catalog?.characters?.firstOrNull { it.imageUrl.isNotBlank() }?.imageUrl
                        "manga" -> catalog?.manga?.firstOrNull { it.imageUrl.isNotBlank() }?.imageUrl
                        else -> null
                    }.orEmpty()
                    SectionTile(item, image, Modifier.weight(1f)) { onOpen(item) }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        item {
            Column(Modifier.fillMaxWidth().background(Panel).border(1.dp, Hairline).padding(17.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("من داخل الأرشيف", color = InkText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricTile("الشخصيات", catalog?.characters?.size, Modifier.weight(1f))
                    MetricTile("المسابقات", catalog?.trivia?.size, Modifier.weight(1f))
                    MetricTile("المانجا", catalog?.manga?.size, Modifier.weight(1f))
                }
                when {
                    loadError -> Text("تعذر تحميل الفهرس المحلي.", color = Muted, fontSize = 11.sp)
                    catalog == null -> CircularProgressIndicator(color = Blue, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    else -> Text("المعروض حاليًا بيانات مرجعية محدودة، وسيظهر المحتوى المعتمد عند إضافته.", color = Muted, fontSize = 10.sp, lineHeight = 17.sp)
                }
            }
        }
    }
}

@Composable
private fun SectionTile(section: ConanSection, imageUrl: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier = modifier.clip(RoundedCornerShape(4.dp)).background(Panel)
            .border(1.dp, Hairline, RoundedCornerShape(4.dp)).clickable(onClick = onClick)
    ) {
        Box(Modifier.fillMaxWidth().height(118.dp).background(Raised)) {
            if (imageUrl.isNotBlank()) {
                AsyncImage(model = imageUrl, contentDescription = section.title, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x88000000)))))
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(section.glyph, color = Blue.copy(alpha = .55f), fontSize = 44.sp, fontWeight = FontWeight.Light)
                }
            }
            Text(section.key.uppercase(), Modifier.align(Alignment.TopStart).padding(10.dp), color = if (imageUrl.isNotBlank()) Color.White else Red, fontSize = 8.sp, letterSpacing = 1.sp)
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 13.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(section.title, color = InkText, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(section.subtitle, color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text("استكشف القسم  ↗", color = Blue, fontSize = 10.sp, fontWeight = FontWeight.Bold)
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
            Text(value?.toString() ?: "—", color = Blue, fontSize = 21.sp, fontWeight = FontWeight.Bold)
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
            OutlinedButton(onClick = onBack, colors = ButtonDefaults.outlinedButtonColors(contentColor = Blue)) { Text("رجوع") }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(section.title, color = InkText, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
                Text("تصفح المحتوى المتاح", color = Muted, fontSize = 11.sp)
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
        shape = RoundedCornerShape(4.dp),
        colors = CardDefaults.cardColors(containerColor = Panel),
        border = androidx.compose.foundation.BorderStroke(1.dp, Hairline)
    ) {
        Row(Modifier.fillMaxWidth().padding(11.dp), verticalAlignment = Alignment.CenterVertically) {
            if (item.imageUrl.isNotBlank()) {
                AsyncImage(
                    model = item.imageUrl, contentDescription = item.title,
                    modifier = Modifier.size(width = 88.dp, height = 108.dp).clip(RoundedCornerShape(3.dp)),
                    contentScale = ContentScale.Crop
                )
            } else {
                Surface(Modifier.size(width = 88.dp, height = 108.dp), color = Raised, shape = RoundedCornerShape(3.dp)) {
                    Box(contentAlignment = Alignment.Center) { Text("DC", color = Blue, fontWeight = FontWeight.Black, fontSize = 22.sp) }
                }
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(item.title, color = InkText, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (item.subtitle.isNotBlank()) Text(item.subtitle, color = Red, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (item.description.isNotBlank()) Text(item.description, color = Muted, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = onFavorite) { Text(if (favorite) "♥" else "♡", color = if (favorite) Red else Muted, fontSize = 21.sp) }
        }
    }
}

@Composable
private fun SearchScreen(catalog: ConanCatalogData?, query: String, onQuery: (String) -> Unit, onOpen: (ConanCatalogItem) -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Text("البحث", color = InkText, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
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
private fun FavoritesScreen(catalog: ConanCatalogData?, ids: Set<String>, onToggleFavorite: (String) -> Unit, onOpen: (ConanCatalogItem) -> Unit) {
    val all = catalog?.let { it.episodes + it.movies + it.specials + it.characters + it.manga + it.trivia + it.news }.orEmpty()
    val saved = all.filter { it.id in ids }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Text("المفضلة", color = InkText, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(10.dp))
        if (saved.isEmpty()) EmptyMessage("العناصر التي تضيفها للمفضلة ستظهر هنا.")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(saved, key = { it.id }) { CatalogRow(it, true, { onToggleFavorite(it.id) }) { onOpen(it) } }
        }
    }
}

@Composable
private fun SettingsScreen(onTelegramLogin: () -> Unit, onStaffAccess: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Ink).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("الإعدادات", color = InkText, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
        Card(shape = RoundedCornerShape(4.dp), colors = CardDefaults.cardColors(containerColor = Panel), border = androidx.compose.foundation.BorderStroke(1.dp, Hairline)) {
            Column(Modifier.fillMaxWidth().padding(18.dp)) {
                Text("حساب المشاهدة", color = InkText, fontWeight = FontWeight.Bold)
                val telegramStatus = TelegramSessionProvider.get(LocalContext.current).status
                Text(
                    if (telegramStatus.state == TelegramUserSession.AuthState.READY) "حساب تيليجرام متصل على هذا الجهاز."
                    else "سجّل الدخول بحسابك لتشغيل الحلقات مباشرة من قناة التخزين.",
                    color = Muted,
                    fontSize = 12.sp
                )
                Button(onClick = onTelegramLogin, modifier = Modifier.fillMaxWidth()) {
                    Text(if (telegramStatus.state == TelegramUserSession.AuthState.READY) "إدارة اتصال تيليجرام" else "تسجيل الدخول بتليجرام")
                }
            }
        }
        Card(shape = RoundedCornerShape(4.dp), colors = CardDefaults.cardColors(containerColor = Panel), border = androidx.compose.foundation.BorderStroke(1.dp, Hairline)) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("فريق الإدارة", color = InkText, fontWeight = FontWeight.Bold)
                Text("دخول منفصل للمالك والمدير والمشرفين، مع طلب انضمام وموافقة وصلاحيات حسب الدور.", color = Muted, fontSize = 12.sp)
                Button(onClick = onStaffAccess, modifier = Modifier.fillMaxWidth()) { Text("دخول الإدارة / طلب انضمام") }
            }
        }
    }
}

@Composable
private fun EmptyMessage(message: String) {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(message, color = Muted, fontSize = 13.sp, lineHeight = 21.sp)
    }
}

@Composable
private fun BottomNavigation(current: String, onSelect: (String) -> Unit) {
    Surface(color = Panel, shadowElevation = 8.dp, border = androidx.compose.foundation.BorderStroke(1.dp, Hairline)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf("home" to "الرئيسية", "favorites" to "المفضلة", "search" to "بحث", "settings" to "الإعدادات").forEach { (key, label) ->
                Column(
                    Modifier.clickable { onSelect(key) }.padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(label, color = if (current == key) Blue else Muted, fontSize = 12.sp, fontWeight = if (current == key) FontWeight.Bold else FontWeight.Medium)
                    if (current == key) {
                        Spacer(Modifier.height(3.dp))
                        Surface(Modifier.width(22.dp).height(3.dp), color = Red, shape = RoundedCornerShape(2.dp)) {}
                    }
                }
            }
        }
    }
}
