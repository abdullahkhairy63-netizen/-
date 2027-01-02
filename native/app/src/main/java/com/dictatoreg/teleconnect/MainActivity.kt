package com.dictatoreg.teleconnect

import android.os.Bundle
import android.content.Intent
import com.dictatoreg.teleconnect.telegram.TelegramAccountLoginActivity
import com.dictatoreg.teleconnect.telegram.TelegramUserSession
import com.dictatoreg.teleconnect.telegram.TelegramSessionProvider
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Detective Conan — cinematic navy, cobalt and restrained crimson.
private val Ink = Color(0xFF080D18)
private val Panel = Color(0xFF111A2A)
private val Raised = Color(0xFF1A2940)
private val Blue = Color(0xFF3478F6)
private val Red = Color(0xFFE34B55)
private val Muted = Color(0xFF9BA8BC)
private val Hairline = Color(0xFF26354B)
private val InkText = Color(0xFFF4F7FC)
private val SoftText = Color(0xFFD3DCEB)

private data class ConanSection(val title: String, val subtitle: String, val key: String, val glyph: String)
private val sections = listOf(
    ConanSection("الحلقات", "المواسم والقضايا", "episodes", "▶"),
    ConanSection("الأفلام", "الأعمال السينمائية", "movies", "▣"),
    ConanSection("الحلقات الخاصة", "الأعمال الخاصة", "specials", "✦"),
    ConanSection("OVA و ONA", "الأعمال الأصلية والقصيرة", "ova", "◇"),
    ConanSection("المانجا", "المجلدات والفصول", "manga", "▤"),
    ConanSection("الشخصيات", "دليل شخصيات كونان", "characters", "♙"),
    ConanSection("الأخبار", "آخر مستجدات كونان", "news", "◉"),
    ConanSection("التصاميم", "تصاميم كونان وخلفياته", "designs", "▧")
)

class MainActivity : ComponentActivity() {
    private var resumeCounter by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Restore the viewer's own TDLib session after process death so playback
        // does not depend on reopening the login screen first.
        TelegramSessionProvider.get(this).startSavedSession()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Blue, secondary = Red, background = Ink, surface = Panel, onPrimary = Color.White, onBackground = InkText, onSurface = InkText)) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(Modifier.fillMaxSize(), color = Ink) { ConanApp(resumeCounter) }
                }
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
    var entryChoiceDismissed by remember { mutableStateOf(true) }
    var availableUpdate by remember { mutableStateOf<Triple<String, String, String>?>(null) }
    var updateCheckDone by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val latest = withContext(Dispatchers.IO) {
            runCatching {
                val connection = (java.net.URL("https://api.github.com/repos/abdullahkhairy63-netizen/-/releases?per_page=20")
                    .openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10_000
                    readTimeout = 15_000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "Detective-Conan-Android")
                    setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                }
                try {
                    if (connection.responseCode !in 200..299) return@runCatching null
                    val releases = org.json.JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
                    val installedVersionCode = context.packageManager
                        .getPackageInfo(context.packageName, 0).versionCode
                    (0 until releases.length()).mapNotNull { index ->
                        val release = releases.optJSONObject(index) ?: return@mapNotNull null
                        if (release.optBoolean("draft", true)) return@mapNotNull null
                        val tag = release.optString("tag_name")
                        val buildCode = Regex("^detective-conan-build-(\\d+)$")
                            .matchEntire(tag)?.groupValues?.getOrNull(1)?.toIntOrNull()
                            ?: return@mapNotNull null
                        if (buildCode <= installedVersionCode) return@mapNotNull null
                        val assets = release.optJSONArray("assets") ?: org.json.JSONArray()
                        val apk = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
                            .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) }
                            ?: return@mapNotNull null
                        val downloadUrl = apk.optString("browser_download_url")
                        if (!downloadUrl.startsWith("https://github.com/")) return@mapNotNull null
                        buildCode to Triple("0.3.$buildCode", downloadUrl, release.optString("body"))
                    }.maxByOrNull { it.first }?.second
                } finally { connection.disconnect() }
            }.getOrNull()
        }
        availableUpdate = latest
        updateCheckDone = true
    }

    // Platform setup is checked once per app launch, not on every return from
    // login, playback or settings. A failed initial check can be retried explicitly.
    LaunchedEffect(setupRetry) {
        setupLoading = true
        setupError = null
        try {
            val status = withContext(Dispatchers.IO) {
                val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
                require(baseUrl.startsWith("https://") && BuildConfig.SUPABASE_PUBLISHABLE_KEY.isNotBlank()) {
                    "إعدادات Supabase غير مكتملة."
                }
                val connection = (java.net.URL("$baseUrl/functions/v1/staff-access").openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 12_000
                    readTimeout = 20_000
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
                    setRequestProperty("Authorization", "Bearer " + BuildConfig.SUPABASE_PUBLISHABLE_KEY)
                }
                try {
                    connection.outputStream.use { it.write("""{"action":"status"}""".toByteArray(Charsets.UTF_8)) }
                    val code = connection.responseCode
                    val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                        ?.bufferedReader()?.use { it.readText() }.orEmpty()
                    check(code in 200..299) { "تعذر فحص حالة المنصة في Supabase (HTTP $code)." }
                    org.json.JSONObject(body)
                } finally { connection.disconnect() }
            }
            ownerInitialized = status.optBoolean("owner_initialized", false)
            ownerSetupAvailable = status.optBoolean("owner_setup_available", false)
            val storageVerified = status.optBoolean("storage_channel_verified", false)
            if (ownerInitialized == true && !storageVerified) ownerSetupAvailable = true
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
    var nextCursors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var loadingMore by remember { mutableStateOf(false) }
    val catalogScope = rememberCoroutineScope()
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
    var historyRefresh by remember { mutableIntStateOf(0) }
    val historyIds = remember(resumeCounter, historyRefresh) { com.dictatoreg.teleconnect.catalog.ViewerLocalState.history(context) }
    var selected by remember { mutableStateOf<ConanCatalogItem?>(null) }
    var selectedQualities by remember { mutableStateOf(emptyList<com.dictatoreg.teleconnect.catalog.EpisodeQuality>()) }
    var qualityMessage by remember { mutableStateOf<String?>(null) }
    var loadingQualities by remember { mutableStateOf(false) }
    var selectedMangaMedia by remember { mutableStateOf(emptyList<PublicCatalogClient.MangaMediaAsset>()) }
    var mangaMessage by remember { mutableStateOf<String?>(null) }
    var loadingMangaMedia by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val result = withContext(Dispatchers.IO) { runCatching { ConanCatalogRepository.load(context) } }
        val localCatalog = result.getOrNull()
        loadError = result.isFailure
        if (localCatalog != null) {
            val baseUrl = BuildConfig.SUPABASE_URL
            val api = PublicCatalogClient()
            suspend fun fetchType(type: String) = withContext(Dispatchers.IO) {
                runCatching { api.fetchPublishedItemsPage(baseUrl, type) }
                    .onFailure { loadError = true }
                    .getOrDefault(PublicCatalogClient.CatalogPage(emptyList(), null))
            }
            val cursors = mutableMapOf<String, String>()
            val episodePage = if (baseUrl.startsWith("https://")) withContext(Dispatchers.IO) {
                runCatching { api.fetchApprovedEpisodesPage(baseUrl) }
                    .onFailure { loadError = true }
                    .getOrDefault(PublicCatalogClient.CatalogPage(emptyList(), null))
            } else PublicCatalogClient.CatalogPage(emptyList(), null)
            episodePage.nextCursor?.let { cursors["episodes"] = it }
            val moviePage = if (baseUrl.startsWith("https://")) fetchType("movie") else PublicCatalogClient.CatalogPage(emptyList(), null)
            moviePage.nextCursor?.let { cursors["movies"] = it }
            val specialPage = if (baseUrl.startsWith("https://")) fetchType("special") else PublicCatalogClient.CatalogPage(emptyList(), null)
            specialPage.nextCursor?.let { cursors["specials"] = it }
            val ovaPage = if (baseUrl.startsWith("https://")) fetchType("ova") else PublicCatalogClient.CatalogPage(emptyList(), null)
            ovaPage.nextCursor?.let { cursors["ova"] = it }
            val onaPage = if (baseUrl.startsWith("https://")) fetchType("ona") else PublicCatalogClient.CatalogPage(emptyList(), null)
            onaPage.nextCursor?.let { cursors["ona"] = it }
            val mangaPage = if (baseUrl.startsWith("https://")) fetchType("manga") else PublicCatalogClient.CatalogPage(emptyList(), null)
            mangaPage.nextCursor?.let { cursors["manga"] = it }
            val newsPage = if (baseUrl.startsWith("https://")) fetchType("news") else PublicCatalogClient.CatalogPage(emptyList(), null)
            newsPage.nextCursor?.let { cursors["news"] = it }
            val designPage = if (baseUrl.startsWith("https://")) fetchType("design") else PublicCatalogClient.CatalogPage(emptyList(), null)
            designPage.nextCursor?.let { cursors["designs"] = it }
            val postPage = if (baseUrl.startsWith("https://")) fetchType("post") else PublicCatalogClient.CatalogPage(emptyList(), null)
            postPage.nextCursor?.let { cursors["posts"] = it }
            val eventPage = if (baseUrl.startsWith("https://")) fetchType("event") else PublicCatalogClient.CatalogPage(emptyList(), null)
            eventPage.nextCursor?.let { cursors["events"] = it }
            val characterPage = if (baseUrl.startsWith("https://")) withContext(Dispatchers.IO) {
                runCatching { api.fetchPublishedCharactersPage(baseUrl) }
                    .onFailure { loadError = true }
                    .getOrDefault(PublicCatalogClient.CatalogPage(emptyList(), null))
            } else PublicCatalogClient.CatalogPage(emptyList(), null)
            characterPage.nextCursor?.let { cursors["characters"] = it }
            val triviaPage = if (baseUrl.startsWith("https://")) withContext(Dispatchers.IO) {
                runCatching { api.fetchPublishedTriviaPage(baseUrl) }
                    .onFailure { loadError = true }
                    .getOrDefault(PublicCatalogClient.CatalogPage(emptyList(), null))
            } else PublicCatalogClient.CatalogPage(emptyList(), null)
            triviaPage.nextCursor?.let { cursors["trivia"] = it }
            nextCursors = cursors
            catalog = localCatalog.copy(
                episodes = episodePage.items,
                movies = moviePage.items,
                specials = specialPage.items,
                ova = ovaPage.items + onaPage.items,
                manga = mangaPage.items,
                characters = characterPage.items,
                trivia = triviaPage.items,
                news = newsPage.items,
                designs = designPage.items,
                posts = postPage.items,
                events = eventPage.items
            )
        } else {
            catalog = null
        }
    }

    fun requestNextPage(sectionKey: String) {
        if (loadingMore) return
        val cursorKey = if (sectionKey == "ova") {
            if ("ova" in nextCursors) "ova" else "ona"
        } else sectionKey
        val cursor = nextCursors[cursorKey] ?: return
        val currentCatalog = catalog ?: return
        loadingMore = true
        catalogScope.launch {
            val baseUrl = BuildConfig.SUPABASE_URL
            val api = PublicCatalogClient()
            val pageResult = withContext(Dispatchers.IO) {
                runCatching {
                    if (sectionKey == "episodes") api.fetchApprovedEpisodesPage(baseUrl, cursor)
                    else if (sectionKey == "characters") api.fetchPublishedCharactersPage(baseUrl, cursor)
                    else if (sectionKey == "trivia") api.fetchPublishedTriviaPage(baseUrl, cursor)
                    else {
                        val type = when (sectionKey) {
                            "movies" -> "movie"
                            "specials" -> "special"
                            "ova" -> cursorKey
                            "manga" -> "manga"
                            "news" -> "news"
                            "designs" -> "design"
                            "posts" -> "post"
                            "events" -> "event"
                            else -> error("Unsupported catalog section")
                        }
                        api.fetchPublishedItemsPage(baseUrl, type, cursor)
                    }
                }
            }
            pageResult.onSuccess { page ->
                catalog = when (sectionKey) {
                    "episodes" -> currentCatalog.copy(episodes = currentCatalog.episodes + page.items)
                    "movies" -> currentCatalog.copy(movies = currentCatalog.movies + page.items)
                    "specials" -> currentCatalog.copy(specials = currentCatalog.specials + page.items)
                    "ova" -> currentCatalog.copy(ova = currentCatalog.ova + page.items)
                    "manga" -> currentCatalog.copy(manga = currentCatalog.manga + page.items)
                    "characters" -> currentCatalog.copy(characters = currentCatalog.characters + page.items)
                    "trivia" -> currentCatalog.copy(trivia = currentCatalog.trivia + page.items)
                    "news" -> currentCatalog.copy(news = currentCatalog.news + page.items)
                    "designs" -> currentCatalog.copy(designs = currentCatalog.designs + page.items)
                    "posts" -> currentCatalog.copy(posts = currentCatalog.posts + page.items)
                    "events" -> currentCatalog.copy(events = currentCatalog.events + page.items)
                    else -> currentCatalog
                }
                nextCursors = if (page.nextCursor == null) nextCursors - cursorKey
                    else nextCursors + (cursorKey to page.nextCursor)
            }.onFailure { loadError = true }
            loadingMore = false
        }
    }

    LaunchedEffect(selected?.id) {
        val item = selected
        selectedQualities = emptyList()
        qualityMessage = null
        selectedMangaMedia = emptyList()
        mangaMessage = null
        loadingQualities = false
        loadingMangaMedia = false
        val baseUrl = BuildConfig.SUPABASE_URL
        if (item != null && item.kind.lowercase() == "chapter") {
            if (baseUrl.isBlank()) {
                mangaMessage = "فهرس المكتبة المركزية غير مربوط في إعدادات النسخة."
            } else {
                loadingMangaMedia = true
                val result = withContext(Dispatchers.IO) {
                    runCatching { PublicCatalogClient().fetchMangaMedia(baseUrl, item.remoteSlug, item.entryNumber) }
                }
                result.onSuccess {
                    selectedMangaMedia = it.media
                    mangaMessage = it.message
                }.onFailure {
                    mangaMessage = "تعذر جلب ملف الفصل: ${it.message ?: "خطأ اتصال"}"
                }
                loadingMangaMedia = false
            }
        } else if (item != null && item.kind.lowercase() in setOf("episode", "movie", "special", "ova", "event", "video")) {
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
                            standalone = item.kind.lowercase() in setOf("movie", "special", "ova", "ona", "event")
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

    availableUpdate?.let { update ->
        AlertDialog(
            onDismissRequest = { availableUpdate = null },
            title = { Text("تحديث جديد متاح") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("الإصدار الحالي: ${BuildConfig.VERSION_NAME}")
                    Text("الإصدار الجديد: ${update.first}")
                    if (update.third.isNotBlank()) Text(update.third.take(700))
                    Text("سيتم تنزيل التحديث عبر مدير التنزيلات. عند اكتماله افتح إشعار التنزيل واضغط تثبيت؛ أندرويد سيطلب تأكيدك النهائي.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    runCatching {
                        require(update.second.startsWith("https://github.com/")) { "رابط التحديث غير موثوق." }
                        val request = android.app.DownloadManager.Request(android.net.Uri.parse(update.second))
                            .setTitle("تحديث المتحري الصغير")
                            .setDescription("جارٍ تنزيل الإصدار ${update.first}")
                            .setMimeType("application/vnd.android.package-archive")
                            .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                            .setAllowedOverMetered(true)
                            .setAllowedOverRoaming(false)
                            .setDestinationInExternalFilesDir(
                                context,
                                android.os.Environment.DIRECTORY_DOWNLOADS,
                                "Detective-Conan-${update.first}.apk"
                            )
                        val manager = context.getSystemService(android.content.Context.DOWNLOAD_SERVICE) as android.app.DownloadManager
                        manager.enqueue(request)
                        android.widget.Toast.makeText(context, "بدأ تنزيل التحديث. افتح إشعار اكتمال التنزيل لتثبيته.", android.widget.Toast.LENGTH_LONG).show()
                    }.onFailure {
                        android.widget.Toast.makeText(context, "تعذر بدء تنزيل التحديث: ${it.message ?: "خطأ غير معروف"}", android.widget.Toast.LENGTH_LONG).show()
                    }
                    availableUpdate = null
                }) { Text("تنزيل التحديث") }
            },
            dismissButton = { TextButton(onClick = { availableUpdate = null }) { Text("لاحقًا") } }
        )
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
                "المنصة تحتاج إكمال إعداد المالك وقناة التخزين عبر Supabase.",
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
        AppTopBar(onProfile = { tab = "settings"; section = null }, onSearch = { tab = "search"; section = null })

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                section?.key == "episodes" || section?.key == "manga" -> NumberedSlotsScreen(
                    type = section!!.key, onBack = { section = null }, onOpen = { selected = it }
                )
                section != null -> SectionScreen(
                    section = section!!, catalog = catalog, favorites = favorites,
                    onToggleFavorite = { id -> toggleFavorite(id) },
                    onOpenItem = { selected = it }, onBack = { section = null },
                    canLoadMore = if (section!!.key == "ova") ("ova" in nextCursors || "ona" in nextCursors) else section!!.key in nextCursors,
                    loadingMore = loadingMore,
                    onLoadMore = { requestNextPage(section!!.key) }
                )
                tab == "home" -> HomeScreen(catalog, loadError, { section = it })
                tab == "search" -> SearchScreen(catalog, query, { query = it }, { selected = it })
                tab == "favorites" -> FavoritesScreen(catalog, favorites, { id -> toggleFavorite(id) }, { selected = it })
                tab == "history" -> HistoryScreen(catalog, historyIds, onClear = { com.dictatoreg.teleconnect.catalog.ViewerLocalState.clearHistory(context); historyRefresh++ }) { selected = it }
                else -> SettingsScreen(
                    onTelegramLogin = { context.startActivity(Intent(context, TelegramAccountLoginActivity::class.java)) },
                    onStaffAccess = { context.startActivity(Intent(context, StaffManagementActivity::class.java)) }
                )
            }
        }
        Text(
            "فكّر بغيرك… لا تنسَ شعب الخيام، فهناك من لم يجد مأوى لينام. 💔🇵🇸",
            modifier = Modifier.fillMaxWidth().background(Panel).padding(horizontal = 10.dp, vertical = 6.dp),
            color = Muted, fontSize = 10.sp, textAlign = TextAlign.Center
        )
        BottomNavigation(tab) { tab = it; section = null }
    }

    selected?.let { item ->
        ConanItemDetailDialog(
            item = item,
            // Until the public shared-library endpoint is connected, expose no fabricated qualities.
            qualities = selectedQualities,
            qualityMessage = if (loadingQualities) "جاري تحميل الجودات المتاحة…" else qualityMessage,
            mangaMedia = selectedMangaMedia,
            mangaMessage = mangaMessage,
            mangaLoading = loadingMangaMedia,
            onDismiss = { selected = null }
        )
    }
}

@Composable
private fun AppTopBar(onProfile: () -> Unit, onSearch: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 17.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(Blue, Color(0xFF1B3C78)))), contentAlignment = Alignment.Center) {
            Text("م", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text("المتحري الصغير", color = InkText, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
            Text("عالم كونان بين يديك", color = Muted, fontSize = 10.sp)
        }
        IconAction("⌕", "بحث", onSearch)
        Spacer(Modifier.width(8.dp))
        IconAction("☻", "حسابي", onProfile)
    }
}

@Composable
private fun IconAction(glyph: String, description: String, onClick: () -> Unit) {
    Surface(Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).clickable(onClick = onClick), color = Raised, shape = RoundedCornerShape(13.dp)) {
        Box(contentAlignment = Alignment.Center) { Text(glyph, color = SoftText, fontSize = 21.sp) }
    }
}

@Composable
private fun FirstLaunchStatusScreen(message: String) {
    Box(Modifier.fillMaxSize().background(Ink).padding(28.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(68.dp).clip(RoundedCornerShape(22.dp)).background(Raised), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Blue, strokeWidth = 3.dp, modifier = Modifier.size(30.dp))
            }
            Text("المتحري الصغير", color = InkText, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            Text(message, color = Muted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun FirstLaunchErrorScreen(message: String, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Ink).padding(24.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Panel).border(1.dp, Hairline, RoundedCornerShape(22.dp)).padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("تعذر الاتصال", color = InkText, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            Text(message, color = Muted, fontSize = 13.sp, lineHeight = 21.sp)
            Button(onClick = onRetry, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(15.dp)) { Text("إعادة المحاولة", fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun FirstOwnerWelcomeScreen(onStartSetup: () -> Unit, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF101D32), Ink))).padding(22.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Panel).border(1.dp, Hairline, RoundedCornerShape(26.dp)).padding(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(58.dp).clip(RoundedCornerShape(18.dp)).background(Blue.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
                Text("م", color = Blue, fontSize = 30.sp, fontWeight = FontWeight.Black)
            }
            Text("أهلًا بك في المتحري الصغير", color = InkText, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
            Text("دي أول مرة يتم فيها تشغيل المنصة. هنبدأ بتأسيس حساب المالك وربط قناة التخزين الخاصة والبوت، وبعدها تفتح تجربة المشاهدة.", color = Muted, fontSize = 13.sp, lineHeight = 22.sp)
            Button(onClick = onStartSetup, modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(15.dp)) { Text("ابدأ تأسيس المنصة", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
            TextButton(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Text("تحديث الحالة", color = SoftText) }
        }
    }
}

@Composable
private fun EntryChoiceScreen(onViewer: () -> Unit, onStaff: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF101D32), Ink))).padding(22.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Panel).border(1.dp, Hairline, RoundedCornerShape(26.dp)).padding(22.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
            Text("أهلاً بعودتك", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text("تدخل منين النهارده؟", color = InkText, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold)
            Text("اختار وضع الاستخدام المناسب ليك.", color = Muted, fontSize = 13.sp)
            Button(onClick = onViewer, modifier = Modifier.fillMaxWidth().height(58.dp), shape = RoundedCornerShape(16.dp)) { Text("ابدأ المشاهدة", fontSize = 16.sp, fontWeight = FontWeight.Bold) }
            OutlinedButton(onClick = onStaff, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(16.dp), colors = ButtonDefaults.outlinedButtonColors(contentColor = SoftText)) { Text("إضافة محتوى / دخول الإدارة", fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun HomeScreen(catalog: ConanCatalogData?, loadError: Boolean, onOpen: (ConanSection) -> Unit) {
    val heroImage = catalog?.episodes?.firstOrNull { it.imageUrl.isNotBlank() }?.imageUrl.orEmpty()
    LazyColumn(Modifier.fillMaxSize().background(Ink), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 17.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(21.dp)) {
        item {
            Box(Modifier.fillMaxWidth().height(286.dp).clip(RoundedCornerShape(22.dp)).background(Raised)) {
                if (heroImage.isNotBlank()) AsyncImage(model = heroImage, contentDescription = "المتحري الصغير", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x11050A13), Color(0xE9080D18), Color(0xFF080D18)))))
                Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Surface(color = Blue.copy(alpha = .2f), shape = RoundedCornerShape(50.dp)) {
                        Text("عالم المحقق كونان", Modifier.padding(horizontal = 11.dp, vertical = 6.dp), color = Color(0xFF9CC0FF), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                    Text("كل لغز وراه\nحكاية.", color = Color.White, fontSize = 29.sp, lineHeight = 37.sp, fontWeight = FontWeight.ExtraBold)
                    Text("حلقات • أفلام • مانجا • شخصيات", color = Color(0xFFD1D9E7), fontSize = 12.sp)
                    Button(onClick = { onOpen(sections[0]) }, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = Blue, contentColor = Color.White)) {
                        Text("تصفح الحلقات  ←", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("اكتشف عالم كونان", color = InkText, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                    Text("اختار القسم وابدأ رحلتك", color = Muted, fontSize = 11.sp)
                }
                Text("${sections.size.toString().padStart(2, '0')} أقسام", color = Blue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        items(sections.chunked(2)) { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                pair.forEach { item ->
                    val image = when (item.key) {
                        "episodes" -> catalog?.episodes?.firstOrNull { it.imageUrl.isNotBlank() }?.imageUrl
                        "movies" -> catalog?.movies?.firstOrNull { it.imageUrl.isNotBlank() }?.imageUrl
                        "specials" -> catalog?.specials?.firstOrNull { it.imageUrl.isNotBlank() }?.imageUrl
                        "ova" -> catalog?.ova?.firstOrNull { it.imageUrl.isNotBlank() }?.imageUrl
                        "posts" -> catalog?.posts?.firstOrNull { it.imageUrl.isNotBlank() }?.imageUrl
                        "characters" -> catalog?.characters?.firstOrNull { it.imageUrl.isNotBlank() }?.imageUrl
                        "designs" -> catalog?.designs?.firstOrNull { it.imageUrl.isNotBlank() }?.imageUrl
                        "manga" -> catalog?.manga?.firstOrNull { it.imageUrl.isNotBlank() }?.imageUrl
                        else -> null
                    }.orEmpty()
                    SectionTile(item, image, Modifier.weight(1f)) { onOpen(item) }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel).border(1.dp, Hairline, RoundedCornerShape(18.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                Text("داخل المكتبة", color = InkText, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricTile("الشخصيات", catalog?.characters?.size, Modifier.weight(1f))
                    MetricTile("المانجا", catalog?.manga?.size, Modifier.weight(1f))
                }
                when {
                    loadError -> Text("تعذر تحميل الفهرس. اسحب للتحديث لاحقًا.", color = Muted, fontSize = 11.sp)
                    catalog == null -> CircularProgressIndicator(color = Blue, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    else -> Text("المحتوى الجديد يظهر هنا بعد اعتماده من الإدارة.", color = Muted, fontSize = 10.sp)
                }
            }
        }
    }
}

@Composable
private fun SectionTile(section: ConanSection, imageUrl: String, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.animateContentSize().clip(RoundedCornerShape(17.dp)).background(Panel).border(1.dp, Hairline, RoundedCornerShape(17.dp)).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().height(112.dp).background(Raised)) {
            if (imageUrl.isNotBlank()) {
                AsyncImage(model = imageUrl, contentDescription = section.title, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99080D18)))))
            } else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(section.glyph, color = Blue.copy(alpha = .8f), fontSize = 39.sp, fontWeight = FontWeight.Light)
            }
            Surface(Modifier.align(Alignment.TopStart).padding(9.dp), color = Color(0xAA080D18), shape = RoundedCornerShape(7.dp)) {
                Text(section.key.uppercase(), Modifier.padding(horizontal = 7.dp, vertical = 4.dp), color = Color.White, fontSize = 8.sp, letterSpacing = .7.sp)
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(section.title, color = InkText, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(section.subtitle, color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("استكشف  ←", color = Color(0xFF79A9FF), fontSize = 10.sp, fontWeight = FontWeight.Bold)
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
    Surface(modifier, color = Raised, shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.fillMaxWidth().padding(11.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(value?.toString() ?: "—", color = Color(0xFF8BB4FF), fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(label, color = Muted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun SectionScreen(
    section: ConanSection, catalog: ConanCatalogData?, favorites: Set<String>,
    onToggleFavorite: (String) -> Unit, onOpenItem: (ConanCatalogItem) -> Unit, onBack: () -> Unit,
    canLoadMore: Boolean, loadingMore: Boolean, onLoadMore: () -> Unit
) {
    val rows = when (section.key) {
        "episodes" -> catalog?.episodes.orEmpty()
        "movies" -> catalog?.movies.orEmpty()
        "specials" -> catalog?.specials.orEmpty()
        "ova" -> catalog?.ova.orEmpty()
        "posts" -> catalog?.posts.orEmpty()
        "characters" -> catalog?.characters.orEmpty()
        "designs" -> catalog?.designs.orEmpty()
        "manga" -> catalog?.manga.orEmpty()
        "trivia" -> catalog?.trivia.orEmpty()
        "posts" -> catalog?.posts.orEmpty()
        "news" -> catalog?.news.orEmpty()
        "events" -> catalog?.events.orEmpty()
        else -> emptyList()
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
                    if (section.key == "news") {
                        NewsPostCard(item) { onOpenItem(item) }
                    } else {
                        CatalogRow(item, item.id in favorites, { onToggleFavorite(item.id) }) { onOpenItem(item) }
                    }
                }
                if (canLoadMore) {
                    item {
                        OutlinedButton(
                            onClick = onLoadMore,
                            enabled = !loadingMore,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                        ) {
                            if (loadingMore) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            else Text("تحميل المزيد")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogRow(item: ConanCatalogItem, favorite: Boolean, onFavorite: () -> Unit, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Panel),
        border = androidx.compose.foundation.BorderStroke(1.dp, Hairline)
    ) {
        Row(Modifier.fillMaxWidth().padding(11.dp), verticalAlignment = Alignment.CenterVertically) {
            if (item.imageUrl.isNotBlank()) {
                AsyncImage(
                    model = item.imageUrl, contentDescription = item.title,
                    modifier = Modifier.size(width = 88.dp, height = 108.dp).clip(RoundedCornerShape(11.dp)),
                    contentScale = ContentScale.Crop
                )
            } else {
                Surface(Modifier.size(width = 88.dp, height = 108.dp), color = Raised, shape = RoundedCornerShape(11.dp)) {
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
private fun NewsPostCard(item: ConanCatalogItem, onClick: () -> Unit) {
    val context = LocalContext.current
    val session = remember { TelegramSessionProvider.get(context) }
    var previewFile by remember(item.id) { mutableStateOf<java.io.File?>(null) }
    var previewFailed by remember(item.id) { mutableStateOf(false) }
    LaunchedEffect(item.id, session.status.state) {
        val firstImage = item.newsMedia.firstOrNull { it.mediaKind == "image" }
        if (firstImage != null && session.status.state == TelegramUserSession.AuthState.READY && previewFile == null) {
            runCatching {
                withContext(Dispatchers.IO) {
                    val remote = session.resolveApprovedMessage(firstImage.telegramChatId, firstImage.telegramMessageId)
                    session.downloadApprovedMedia(remote)
                }
            }.onSuccess { previewFile = it }
             .onFailure { previewFailed = true }
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Panel),
        border = androidx.compose.foundation.BorderStroke(1.dp, Hairline)
    ) {
        Column(Modifier.fillMaxWidth().padding(11.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(item.title, color = InkText, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            when {
                previewFile?.isFile == true -> AsyncImage(
                    model = previewFile,
                    contentDescription = item.title,
                    modifier = Modifier.fillMaxWidth().height(210.dp).clip(RoundedCornerShape(12.dp)),
                    contentScale = ContentScale.Crop
                )
                item.newsMedia.any { it.mediaKind == "video" || it.mediaKind == "animation" } ->
                    Surface(Modifier.fillMaxWidth().height(150.dp), color = Raised, shape = RoundedCornerShape(12.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("▶  فيديو مرفق", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                item.newsMedia.any { it.mediaKind == "image" } ->
                    Surface(Modifier.fillMaxWidth().height(120.dp), color = Raised, shape = RoundedCornerShape(12.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(if (previewFailed) "تعذر تحميل معاينة الصورة" else "صورة مرفقة", color = Muted)
                        }
                    }
            }
            if (item.description.isNotBlank()) {
                Text(item.description, color = SoftText, fontSize = 12.sp, lineHeight = 19.sp)
            }
            val attachments = item.newsMedia.size
            if (attachments > 0) {
                Text(
                    "مرفقات تيليجرام: $attachments  •  اضغط لعرض المنشور كاملًا",
                    color = Blue,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun SearchScreen(catalog: ConanCatalogData?, query: String, onQuery: (String) -> Unit, onOpen: (ConanCatalogItem) -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text("ابحث في عالم كونان", color = InkText, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 18.dp))
        Text("حلقات، أفلام، شخصيات ومانجا", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
        OutlinedTextField(query, onQuery, Modifier.fillMaxWidth().padding(vertical = 14.dp), label = { Text("اكتب اسم الحلقة أو الشخصية") }, singleLine = true, shape = RoundedCornerShape(15.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Blue, unfocusedBorderColor = Hairline, focusedTextColor = InkText, unfocusedTextColor = InkText, focusedLabelColor = Blue, unfocusedLabelColor = Muted, cursorColor = Blue))
        val all = catalog?.let { it.episodes + it.movies + it.specials + it.ova + it.characters + it.designs + it.manga + it.trivia + it.news + it.posts }.orEmpty()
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
private fun HistoryScreen(
    catalog: ConanCatalogData?,
    ids: List<String>,
    onClear: () -> Unit,
    onOpen: (ConanCatalogItem) -> Unit
) {
    val all = catalog?.let { it.episodes + it.movies + it.specials + it.ova + it.characters + it.designs + it.manga + it.trivia + it.news + it.posts }.orEmpty()
    val byId = all.associateBy { it.id }
    val watched = ids.mapNotNull { byId[it] }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("سجل المشاهدة", color = InkText, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                Text("الأحدث أولًا • آخر 100 عنصر على هذا الجهاز", color = Muted, fontSize = 11.sp)
            }
            if (ids.isNotEmpty()) {
                TextButton(onClick = onClear) { Text("مسح السجل", color = Red, fontSize = 12.sp) }
            }
        }
        if (watched.isEmpty()) EmptyMessage("الحلقات والأفلام التي تشاهدها ستظهر هنا.")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(watched, key = { it.id }) { CatalogRow(it, false, {}) { onOpen(it) } }
        }
    }
}

@Composable
private fun FavoritesScreen(catalog: ConanCatalogData?, ids: Set<String>, onToggleFavorite: (String) -> Unit, onOpen: (ConanCatalogItem) -> Unit) {
    val all = catalog?.let { it.episodes + it.movies + it.specials + it.ova + it.characters + it.designs + it.manga + it.trivia + it.news + it.posts }.orEmpty()
    val saved = all.filter { it.id in ids }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text("قائمتك المفضلة", color = InkText, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 18.dp))
        Text("كل اللي حفظته هتلاقيه هنا", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
        if (saved.isEmpty()) EmptyMessage("العناصر التي تضيفها للمفضلة ستظهر هنا.")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(saved, key = { it.id }) { CatalogRow(it, true, { onToggleFavorite(it.id) }) { onOpen(it) } }
        }
    }
}

@Composable
private fun SettingsScreen(onTelegramLogin: () -> Unit, onStaffAccess: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Ink).verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Text("حسابك وإعداداتك", color = InkText, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        Text("إدارة الاتصال والوصول للمنصة", color = Muted, fontSize = 11.sp)
        val settingsContext = LocalContext.current
        val telegramStatus = TelegramSessionProvider.get(settingsContext).status
        var notificationsEnabled by remember {
            mutableStateOf(settingsContext.getSharedPreferences("conan_user_data", android.content.Context.MODE_PRIVATE)
                .getBoolean("notifications_enabled", true))
        }
        Surface(Modifier.fillMaxWidth(), color = Panel, shape = RoundedCornerShape(18.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Hairline)) {
            Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = Blue.copy(alpha = .16f), shape = RoundedCornerShape(12.dp)) {
                        Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) { Text("✈", color = Color(0xFF8BB4FF), fontSize = 20.sp) }
                    }
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text("حساب تيليجرام", color = InkText, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(if (telegramStatus.state == TelegramUserSession.AuthState.READY) "متصل على هذا الجهاز" else "مطلوب لتشغيل الحلقات من التخزين الخاص", color = Muted, fontSize = 11.sp)
                    }
                    Text(if (telegramStatus.state == TelegramUserSession.AuthState.READY) "متصل" else "غير متصل", color = if (telegramStatus.state == TelegramUserSession.AuthState.READY) Color(0xFF54C58A) else Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                Button(onClick = onTelegramLogin, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(13.dp)) {
                    Text(if (telegramStatus.state == TelegramUserSession.AuthState.READY) "إدارة اتصال تيليجرام" else "ربط حساب تيليجرام", fontWeight = FontWeight.Bold)
                }
            }
        }
        Surface(Modifier.fillMaxWidth(), color = Panel, shape = RoundedCornerShape(18.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Hairline)) {
            Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("مساحة الإدارة", color = InkText, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text("دخول المالك والمدير والمشرفين وإدارة طلبات الانضمام حسب الصلاحيات.", color = Muted, fontSize = 12.sp, lineHeight = 19.sp)
                OutlinedButton(onClick = onStaffAccess, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(13.dp), colors = ButtonDefaults.outlinedButtonColors(contentColor = SoftText)) {
                    Text("إضافة محتوى / دخول الإدارة", fontWeight = FontWeight.Bold)
                }
            }
        }
        Surface(Modifier.fillMaxWidth(), color = Panel, shape = RoundedCornerShape(18.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Hairline)) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("إشعارات المحتوى الجديد", color = InkText, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text("تنبيه عند نشر الحلقات والأخبار والمنشورات", color = Muted, fontSize = 10.sp)
                }
                Switch(checked = notificationsEnabled, onCheckedChange = {
                    notificationsEnabled = it
                    settingsContext.getSharedPreferences("conan_user_data", android.content.Context.MODE_PRIVATE)
                        .edit().putBoolean("notifications_enabled", it).apply()
                })
            }
        }
        TextButton(onClick = {
            settingsContext.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://t.me/detective1196")))
        }, modifier = Modifier.fillMaxWidth()) { Text("القناة الرسمية") }
        TextButton(onClick = {
            settingsContext.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://t.me/Dictator_EG")))
        }, modifier = Modifier.fillMaxWidth()) { Text("المطور") }
        TextButton(onClick = {
            settingsContext.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("http://t.me/Detective1196?direct")))
        }, modifier = Modifier.fillMaxWidth()) { Text("الدعم الفني") }
        Surface(Modifier.fillMaxWidth(), color = Panel, shape = RoundedCornerShape(18.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Hairline)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("المتحري الصغير  •  Detective Conan", color = Muted, fontSize = 11.sp)
                TextButton(onClick = {
                    settingsContext.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://t.me/detective1196")))
                }) { Text("قناة المالك", color = Color(0xFF8BB4FF), fontWeight = FontWeight.Bold) }
                Text("تطوير", color = Muted, fontSize = 11.sp)
                TextButton(onClick = {
                    settingsContext.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://t.me/Dictator_EG")))
                }) { Text("Dictator_EG", color = Color(0xFF8BB4FF), fontWeight = FontWeight.Bold) }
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
    Surface(color = Panel, shadowElevation = 14.dp, border = androidx.compose.foundation.BorderStroke(1.dp, Hairline)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
            listOf(Triple("home", "⌂", "الرئيسية"), Triple("history", "◷", "المشاهدة"), Triple("favorites", "♡", "المفضلة"), Triple("settings", "⚙", "حسابي")).forEach { item ->
                val key = item.first
                val glyph = item.second
                val label = item.third
                val selected = current == key
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable { onSelect(key) }
                        .background(if (selected) Blue.copy(alpha = .14f) else Color.Transparent)
                        .padding(vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(glyph, color = if (selected) Color(0xFF8BB4FF) else Muted, fontSize = 21.sp, fontWeight = FontWeight.Medium)
                    Text(label, color = if (selected) InkText else Muted, fontSize = 10.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                    if (selected) Surface(Modifier.width(18.dp).height(2.dp), color = Red, shape = RoundedCornerShape(2.dp)) {}
                }
            }
        }
    }
}
