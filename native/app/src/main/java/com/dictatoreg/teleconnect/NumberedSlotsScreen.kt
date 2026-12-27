package com.dictatoreg.teleconnect

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import android.content.Context
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import com.dictatoreg.teleconnect.catalog.ConanCatalogItem
import com.dictatoreg.teleconnect.catalog.PublicCatalogClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private data class NumberSlot(val number: Int, val item: ConanCatalogItem?)

@Composable
internal fun NumberedSlotsScreen(type: String, onBack: () -> Unit, onOpen: (ConanCatalogItem) -> Unit) {
    val context = LocalContext.current
    val cache = remember(context) { context.getSharedPreferences("conan_numbered_catalog", Context.MODE_PRIVATE) }
    var slots by remember(type) { mutableStateOf(emptyList<NumberSlot>()) }
    var next by remember(type) { mutableStateOf<Int?>(1) }
    var loading by remember(type) { mutableStateOf(false) }
    var error by remember(type) { mutableStateOf<String?>(null) }
    var emptyNumber by remember(type) { mutableStateOf<Int?>(null) }
    var requested by remember(type) { mutableIntStateOf(1) }
    var retry by remember(type) { mutableIntStateOf(0) }
    var jumpText by remember(type) { mutableStateOf("") }
    LaunchedEffect(type, requested, retry) {
        val start = requested
        loading = true
        error = null
        try {
            val cacheKey = "$type:$start"
            val cachedAt = cache.getLong("$cacheKey:time", 0L)
            val cacheFresh = System.currentTimeMillis() - cachedAt < 5 * 60 * 1000L
            val cached = cache.getString(cacheKey, null).takeIf { cacheFresh }
            val result = withContext(Dispatchers.IO) {
                val base = BuildConfig.SUPABASE_URL.trimEnd('/')
                require(base.startsWith("https://"))
                val payload = cached ?: PublicCatalogClient()
                    .fetchNumberedSlotsPage(base, type, start).toString()
                    .also {
                        cache.edit().putString(cacheKey, it)
                            .putLong("$cacheKey:time", System.currentTimeMillis()).apply()
                    }
                val root = JSONObject(payload)
                val rows = root.getJSONArray("items")
                val published = (0 until rows.length()).map { i ->
                    val row = rows.getJSONObject(i)
                    val n = row.getInt("number")
                    val entry = row.optJSONObject("entry")
                    val item = if (row.optString("state") == "published" && entry != null) ConanCatalogItem(
                        id = entry.getString("id"), title = entry.optString("title"),
                        description = entry.optString("synopsis").takeUnless { it == "null" }.orEmpty(),
                        kind = if (type == "episodes") "episode" else "chapter",
                        remoteSlug = entry.optString("parent_slug"), entryNumber = n
                    ) else null
                    NumberSlot(n, item)
                }
                val byNumber = published.associateBy { it.number }
                val total = maxOf(if (type == "episodes") 1225 else 1000, root.optInt("total"))
                val page = (start..minOf(start + 19, total)).map { n -> byNumber[n] ?: NumberSlot(n, null) }
                page to if (start + 20 <= total) start + 20 else null
            }
            val refreshedNumbers = result.first.map { it.number }.toSet()
            slots = result.first
            next = result.second
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            error = e.message ?: "تعذر تحميل الفهرس"
        } finally { loading = false }
    }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        TextButton(onClick = onBack) { Text("رجوع") }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (type == "episodes") "الحلقات" else "فصول المانجا", style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = {
                cache.edit().clear().apply()
                slots = emptyList()
                next = 1
                requested = 1
                retry++
            }) { Text("تحديث") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = jumpText,
                onValueChange = { value -> jumpText = value.filter(Char::isDigit).take(4) },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text(if (type == "episodes") "رقم الحلقة" else "رقم الفصل") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
            Button(
                enabled = jumpText.toIntOrNull()?.let { it in 1..if (type == "episodes") 1225 else 1000 } == true && !loading,
                onClick = {
                    val number = jumpText.toIntOrNull() ?: return@Button
                    val maximum = if (type == "episodes") 1225 else 1000
                    val target = number.coerceIn(1, maximum)
                    slots = emptyList()
                    requested = ((target - 1) / 20) * 20 + 1
                }
            ) { Text("اذهب") }
        }
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(slots, key = { it.number }) { slot ->
                OutlinedButton(onClick = { slot.item?.let(onOpen) ?: run { emptyNumber = slot.number } }, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        (if (type == "episodes") "الحلقة ${slot.number}" else "الفصل ${slot.number}") +
                            if (slot.item == null) " • لا شيء هنا" else ""
                    )
                }
            }
            item {
                if (loading) CircularProgressIndicator()
                else if (error != null) {
                    Text(error ?: "")
                    TextButton(onClick = { retry++ }) { Text("إعادة المحاولة") }
                } else if (next != null) Button(onClick = { next?.let { requested = it } }) { Text("تحميل المزيد") }
            }
        }
    }
    emptyNumber?.let {
        AlertDialog(onDismissRequest = { emptyNumber = null }, text = { Text("لا يوجد شيء هنا حتى الآن") },
            confirmButton = { TextButton(onClick = { emptyNumber = null }) { Text("حسنًا") } })
    }
}
