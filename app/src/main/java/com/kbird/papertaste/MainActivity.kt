package com.kbird.papertaste

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.OffsetDateTime
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

// ---------- Model ----------

data class Item(
    val id: String,
    val kind: String,
    val source: String,
    val title: String,
    val summary: String,
    val url: String,
    val published: String,
    val quality: Double,
    val reasons: List<String>,
    val flags: List<String>,
    val authors: List<String> = emptyList(),
    val comment: String = "",
    val primaryCategory: String = "",
    val tier: Int = 0,
    val bodyChars: Int = 0,
    val pdfUrl: String = "",
    val hfGithub: String = "",
    val hfProjectPage: String = "",
    val hfOrg: String = "",
) {
    fun baseScore(nowMs: Long): Double {
        val ageDays = try {
            val then = OffsetDateTime.parse(published).toInstant().toEpochMilli()
            ((nowMs - then).coerceAtLeast(0L)) / 86_400_000.0
        } catch (e: Exception) {
            30.0
        }
        // Same ranking shape as paper-taste: quality x recency, 10-day half-life.
        return quality * 0.5.pow(ageDays / 10.0)
    }

    fun displayDate(): String = published.take(10)

    fun authorByline(maxAuthors: Int = 3): String {
        val parts = ArrayList<String>()
        if (authors.isNotEmpty()) {
            val shown = authors.take(maxAuthors).joinToString(", ")
            parts.add(if (authors.size > maxAuthors) "$shown et al." else shown)
        }
        if (hfOrg.isNotBlank() && hfOrg.length <= 48) {
            parts.add(hfOrg)
        }
        return parts.joinToString(" · ")
    }

    fun estimatedReadMinutes(): Int? {
        if (bodyChars < 1200) return null
        return max(1, bodyChars / 1200)
    }
}

fun parseItems(text: String): List<Item> {
    val out = ArrayList<Item>()
    for (line in text.lineSequence()) {
        val t = line.trim()
        if (t.isEmpty()) continue
        try {
            val o = JSONObject(t)
            val reasons = ArrayList<String>()
            val r = o.optJSONArray("reasons")
            if (r != null) for (i in 0 until r.length()) reasons.add(r.optString(i))
            val flags = ArrayList<String>()
            val f = o.optJSONArray("flags")
            if (f != null) for (i in 0 until f.length()) flags.add(f.optString(i))
            val authors = ArrayList<String>()
            val a = o.optJSONArray("authors")
            if (a != null) {
                for (i in 0 until a.length()) {
                    val entry = a.opt(i)
                    val name = when (entry) {
                        is JSONObject -> entry.optString("name")
                        is String -> entry
                        else -> ""
                    }.trim()
                    if (name.isNotEmpty()) authors.add(name)
                }
            }
            val hf = o.optJSONObject("hf")
            out.add(
                Item(
                    id = o.optString("id"),
                    kind = o.optString("kind"),
                    source = o.optString("source"),
                    title = o.optString("title"),
                    summary = o.optString("summary"),
                    url = o.optString("url"),
                    published = o.optString("published"),
                    quality = o.optDouble("quality", 0.0),
                    reasons = reasons,
                    flags = flags,
                    authors = authors,
                    comment = o.optString("comment"),
                    primaryCategory = o.optString("primary_category"),
                    tier = o.optInt("tier", 0),
                    bodyChars = o.optInt("body_chars", 0),
                    pdfUrl = o.optString("pdf"),
                    hfGithub = hf?.optString("github")?.takeIf { it != "null" } ?: "",
                    hfProjectPage = hf?.optString("project_page")?.takeIf { it != "null" } ?: "",
                    hfOrg = hf?.optString("org")?.takeIf { it != "null" } ?: "",
                )
            )
        } catch (e: Exception) {
            // Skip malformed lines; the feed is machine-generated but be lenient.
        }
    }
    return out
}

// ---------- Taste: term vectors + similarity to liked papers ----------

private val STOPWORDS = setOf(
    "the", "a", "an", "of", "for", "and", "or", "to", "in", "on", "with", "by",
    "from", "at", "as", "is", "are", "we", "our", "this", "that", "it", "its",
    "be", "can", "using", "use", "used", "via", "new", "how", "what", "when",
    "into", "over", "under", "between", "their", "they", "them", "then", "than"
)

fun termVector(item: Item): Map<String, Int> {
    val text = (item.title + " " + item.title + " " + item.summary).lowercase()
    val counts = HashMap<String, Int>()
    for (tok in text.split(Regex("[^a-z0-9]+"))) {
        if (tok.length >= 3 && tok !in STOPWORDS) counts[tok] = (counts[tok] ?: 0) + 1
    }
    return counts
}

fun cosine(a: Map<String, Int>, b: Map<String, Int>): Double {
    if (a.isEmpty() || b.isEmpty()) return 0.0
    var dot = 0.0
    var na = 0.0
    var nb = 0.0
    for ((k, v) in a) {
        na += v * v
        val bv = b[k]
        if (bv != null) dot += v * bv
    }
    for ((_, v) in b) nb += v * v
    if (na == 0.0 || nb == 0.0) return 0.0
    return dot / (sqrt(na) * sqrt(nb))
}

/** Taste boost for a candidate given the liked set: up to +15 points. */
fun tasteBoost(candidate: Item, liked: List<Item>, vectors: Map<String, Map<String, Int>>): Double {
    if (liked.isEmpty()) return 0.0
    val cv = vectors[candidate.id] ?: return 0.0
    val sims = liked.mapNotNull { vectors[it.id]?.let { lv -> cosine(cv, lv) } }
    if (sims.isEmpty()) return 0.0
    val topAvg = sims.sortedDescending().take(3).average()
    if (topAvg.isNaN()) return 0.0
    return minOf(15.0, 40.0 * topAvg)
}

// ---------- Verdicts ----------
// Per item, a set of flags: "like", "keep", "read". Stored as JSON in filesDir.

private fun verdictsFile(ctx: Context) = File(ctx.filesDir, "verdicts.json")
private fun feedCacheFile(ctx: Context) = File(ctx.filesDir, "feed.jsonl")

fun loadVerdicts(ctx: Context): Map<String, Set<String>> {
    val f = verdictsFile(ctx)
    if (!f.exists()) return emptyMap()
    return try {
        val o = JSONObject(f.readText())
        val m = HashMap<String, Set<String>>()
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = o.opt(k)
            val set = HashSet<String>()
            when (v) {
                is JSONArray -> for (i in 0 until v.length()) set.add(v.optString(i))
                is String -> when (v) { // v0.1 format migration
                    "keep" -> set.add("keep")
                    "skip" -> set.add("read")
                }
            }
            if (set.isNotEmpty()) m[k] = set
        }
        m
    } catch (e: Exception) {
        emptyMap()
    }
}

// ---------- Browsing history (every card shown, most recent first) ----------

private fun historyFile(ctx: Context) = File(ctx.filesDir, "history.json")

fun loadHistory(ctx: Context): List<String> {
    val f = historyFile(ctx)
    if (!f.exists()) return emptyList()
    return try {
        val arr = JSONArray(f.readText())
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) out.add(arr.optString(i))
        out
    } catch (e: Exception) {
        emptyList()
    }
}

fun saveHistory(ctx: Context, history: List<String>) {
    try {
        val arr = JSONArray()
        for (id in history.take(500)) arr.put(id)
        historyFile(ctx).writeText(arr.toString())
    } catch (e: Exception) {
        // Local-only; not fatal.
    }
}

fun saveVerdicts(ctx: Context, verdicts: Map<String, Set<String>>) {
    try {
        val o = JSONObject()
        for ((k, v) in verdicts) {
            val arr = JSONArray()
            for (flag in v) arr.put(flag)
            o.put(k, arr)
        }
        verdictsFile(ctx).writeText(o.toString())
    } catch (e: Exception) {
        // Local-only; losing a write is not fatal.
    }
}

// ---------- Saved items: kept/liked papers persist past the 3-day feed window ----------

private fun savedItemsFile(ctx: Context) = File(ctx.filesDir, "saved_items.jsonl")

fun itemToJson(item: Item): String {
    val o = JSONObject()
    o.put("id", item.id)
    o.put("kind", item.kind)
    o.put("source", item.source)
    o.put("title", item.title)
    o.put("summary", item.summary)
    o.put("url", item.url)
    o.put("published", item.published)
    o.put("quality", item.quality)
    val r = JSONArray()
    for (x in item.reasons) r.put(x)
    o.put("reasons", r)
    val f = JSONArray()
    for (x in item.flags) f.put(x)
    o.put("flags", f)
    return o.toString()
}

fun loadSavedItems(ctx: Context): List<Item> {
    val f = savedItemsFile(ctx)
    if (!f.exists()) return emptyList()
    return try {
        parseItems(f.readText())
    } catch (e: Exception) {
        emptyList()
    }
}

fun saveSavedItems(ctx: Context, saved: List<Item>) {
    try {
        savedItemsFile(ctx).writeText(saved.joinToString("\n") { itemToJson(it) })
    } catch (e: Exception) {
        // Local-only; losing a write is not fatal.
    }
}

/** Feed items win on id collisions; saved items outside the feed window are appended. */
fun mergeSaved(feed: List<Item>, saved: List<Item>): List<Item> {
    if (saved.isEmpty()) return feed
    val ids = feed.map { it.id }.toHashSet()
    val extra = saved.filter { it.id !in ids }
    return if (extra.isEmpty()) feed else feed + extra
}

// ---------- Feed ----------

private fun httpGet(url: String): String {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = 15000
    conn.readTimeout = 20000
    conn.setRequestProperty("User-Agent", "paper-taste-reader/0.4")
    conn.setRequestProperty("Accept", "application/json")
    return conn.inputStream.bufferedReader().use { it.readText() }
}

/** Fetch the newest 3 daily item files from the paper-taste repo. Returns combined JSONL. */
fun fetchLatestFeed(): String {
    val listing = httpGet(
        "https://api.github.com/repos/likelytobelaura/paper-taste/contents/data/items"
    )
    val arr = JSONArray(listing)
    val files = ArrayList<Pair<String, String>>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val name = o.optString("name")
        val dl = o.optString("download_url")
        if (name.endsWith(".jsonl") && dl.isNotEmpty()) files.add(name to dl)
    }
    files.sortByDescending { it.first }
    val sb = StringBuilder()
    for ((_, dl) in files.take(3)) {
        sb.append(httpGet(dl))
        sb.append('\n')
    }
    return sb.toString()
}

fun loadLocalFeed(ctx: Context): Pair<List<Item>, String> {
    val cache = feedCacheFile(ctx)
    if (cache.exists()) {
        val items = parseItems(cache.readText())
        if (items.isNotEmpty()) return items to "Cached feed"
    }
    val text = ctx.assets.open("items.jsonl").bufferedReader().use { it.readText() }
    return parseItems(text) to "Bundled snapshot"
}

// ---------- Export: an HTML page of hyperlinks ----------

fun buildPicksHtml(picks: List<Item>): String {
    fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    val sb = StringBuilder()
    sb.append("<p><b>Paper Taste picks</b></p><ul>")
    for (p in picks) {
        sb.append("<li><a href=\"").append(esc(p.url)).append("\">")
            .append(esc(p.title)).append("</a> — ").append(esc(p.source))
            .append(" · quality ").append("%.0f".format(p.quality))
            .append(" · ").append(p.displayDate()).append("</li>")
    }
    sb.append("</ul><p>Shared from Paper Taste Reader.</p>")
    return sb.toString()
}

// ---------- Activity ----------

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PaperTasteTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                ) {
                    App()
                }
            }
        }
    }
}

// ---------- Main App ----------

@Composable
fun App() {
    val ctx = LocalContext.current
    val handler = remember { Handler(Looper.getMainLooper()) }
    val extras = LocalPaperExtras.current

    var items by remember { mutableStateOf<List<Item>>(emptyList()) }
    var feedLabel by remember { mutableStateOf("Loading…") }
    var verdicts by remember { mutableStateOf<Map<String, Set<String>>>(emptyMap()) }
    var tab by rememberSaveable { mutableStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    var deckOrder by remember { mutableStateOf<List<String>>(emptyList()) }
    var query by rememberSaveable { mutableStateOf("") }
    var history by remember { mutableStateOf<List<String>>(emptyList()) }
    var savedItems by remember { mutableStateOf<List<Item>>(emptyList()) }
    var feedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var readingItemId by rememberSaveable { mutableStateOf<String?>(null) }

    val vectors = remember(items) { items.associate { it.id to termVector(it) } }
    val byId = remember(items) { items.associateBy { it.id } }
    val readingItem = readingItemId?.let { byId[it] }
    val likedItems = remember(items, verdicts) {
        items.filter { verdicts[it.id]?.contains("like") == true }
    }

    fun buildDeck(current: Map<String, Set<String>>): List<String> {
        val now = System.currentTimeMillis()
        val savedIds = savedItems.map { it.id }.toHashSet()
        return items
            .filter { item ->
                val v = current[item.id]
                // Saved snapshots that fell out of the feed window anchor the
                // taste model and fill Kept, but they do not re-enter the deck.
                val savedOnly = feedIds.isNotEmpty() && item.id in savedIds && item.id !in feedIds
                v?.contains("read") != true && v?.contains("keep") != true && !savedOnly
            }
            .sortedByDescending { it.baseScore(now) + tasteBoost(it, likedItems, vectors) }
            .map { it.id }
    }

    fun refresh() {
        if (refreshing) return
        refreshing = true
        Thread {
            try {
                val text = fetchLatestFeed()
                val parsed = parseItems(text)
                if (parsed.isNotEmpty()) {
                    try {
                        feedCacheFile(ctx).writeText(text)
                    } catch (_: Exception) {
                    }
                    handler.post {
                        feedIds = parsed.map { it.id }.toHashSet()
                        items = mergeSaved(parsed, savedItems)
                        feedLabel = "Live feed"
                        deckOrder = emptyList()
                        refreshing = false
                    }
                } else {
                    handler.post { refreshing = false }
                }
            } catch (_: Exception) {
                handler.post { refreshing = false }
            }
        }.start()
    }

    LaunchedEffect(Unit) {
        val (local, label) = loadLocalFeed(ctx)
        feedLabel = label
        verdicts = loadVerdicts(ctx)
        history = loadHistory(ctx)
        // Kept/liked papers persist past the feed window via saved_items.jsonl.
        // Heal pre-fix installs: snapshot any current-window keeps/likes now.
        var saved = loadSavedItems(ctx)
        val savedIds = saved.map { it.id }.toHashSet()
        val healed = local.filter { item ->
            val v = verdicts[item.id]
            (v?.contains("keep") == true || v?.contains("like") == true) && item.id !in savedIds
        }
        if (healed.isNotEmpty()) {
            saved = saved + healed
            saveSavedItems(ctx, saved)
        }
        savedItems = saved
        feedIds = local.map { it.id }.toHashSet()
        items = mergeSaved(local, saved)
    }

    fun recordSeen(item: Item) {
        if (history.firstOrNull() == item.id) return
        val next = listOf(item.id) + history.filter { it != item.id }
        history = next
        saveHistory(ctx, next)
    }

    // (Re)build the deck order when the feed lands, refreshes, or verdicts first load.
    LaunchedEffect(items, verdicts.isEmpty(), deckOrder.isEmpty()) {
        if (items.isNotEmpty() && deckOrder.isEmpty()) {
            deckOrder = buildDeck(verdicts)
        }
    }

    fun setFlag(item: Item, flag: String, on: Boolean) {
        val next = HashMap(verdicts)
        val set = HashSet(next[item.id] ?: emptySet())
        if (on) set.add(flag) else set.remove(flag)
        if (set.isEmpty()) next.remove(item.id) else next[item.id] = set
        verdicts = next
        saveVerdicts(ctx, next)
        // Keep the saved-items snapshot in step: an item with keep or like is
        // snapshotted so it survives the feed window; losing both drops it.
        val stillSaved = set.contains("keep") || set.contains("like")
        val hasSnapshot = savedItems.any { it.id == item.id }
        if (stillSaved && !hasSnapshot) {
            val updated = savedItems + item
            savedItems = updated
            saveSavedItems(ctx, updated)
        } else if (!stillSaved && hasSnapshot) {
            val updated = savedItems.filter { it.id != item.id }
            savedItems = updated
            saveSavedItems(ctx, updated)
        }
        if (on && (flag == "keep" || flag == "read")) {
            deckOrder = deckOrder.filter { it != item.id }
        }
    }

    fun openUrl(url: String) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
        }
    }

    fun open(item: Item) = openUrl(item.url)

    fun shareOne(item: Item) {
        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val html = "<a href=\"${esc(item.url)}\">${esc(item.title)}</a> — ${esc(item.source)}" +
            " · quality ${"%.0f".format(item.quality)} · ${item.displayDate()}"
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, item.title)
            putExtra(Intent.EXTRA_TEXT, "${item.title} — ${item.url}")
            putExtra(Intent.EXTRA_HTML_TEXT, html)
        }
        try {
            ctx.startActivity(Intent.createChooser(send, "Share this article"))
        } catch (_: Exception) {
        }
    }

    fun export() {
        val picks = items
            .filter {
                val v = verdicts[it.id]
                v?.contains("keep") == true || v?.contains("like") == true
            }
            .sortedByDescending { it.quality }
        if (picks.isEmpty()) return
        try {
            val plain = picks.joinToString("\n") { "${it.title} — ${it.url}" }
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Paper Taste picks")
                putExtra(Intent.EXTRA_TEXT, plain)
                putExtra(Intent.EXTRA_HTML_TEXT, buildPicksHtml(picks))
            }
            ctx.startActivity(Intent.createChooser(send, "Share picks"))
        } catch (_: Exception) {
        }
    }

    val deck = deckOrder.mapNotNull { byId[it] }
    val kept = items.filter { verdicts[it.id]?.contains("keep") == true }
        .sortedByDescending { it.quality }
    val likeCount = likedItems.size
    val pickCount = kept.size + likedItems.count { verdicts[it.id]?.contains("keep") != true }

    // Hoisted here so the deck position survives tab switches and in-app reader visits.
    val pagerState = rememberPagerState(pageCount = { deck.size })

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
        ) {
            // Masthead
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 12.dp, top = 12.dp, bottom = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Paper Taste",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 22.sp,
                            letterSpacing = (-0.2).sp,
                        ),
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = { refresh() },
                            enabled = !refreshing,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = if (refreshing) "Fetching…" else "Refresh",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (refreshing) extras.mutedInk else MaterialTheme.colorScheme.onBackground,
                            )
                        }
                        TextButton(
                            onClick = { export() },
                            enabled = pickCount > 0,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "Share picks",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (pickCount > 0) MaterialTheme.colorScheme.primary else extras.mutedInk,
                            )
                        }
                    }
                }
                Text(
                    text = "${feedLabel.uppercase()}  ·  ${deck.size} TO READ  ·  ${kept.size} KEPT  ·  $likeCount LIKED",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFeatureSettings = "tnum"
                    ),
                    color = extras.mutedInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            HorizontalDivider(thickness = 0.75.dp, color = extras.hairline)

            // Editorial tab bar
            EditorialTabBar(
                selectedTab = tab,
                keptCount = kept.size,
                onSelect = { tab = it },
            )

            HorizontalDivider(thickness = 0.75.dp, color = extras.hairline)

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    0 -> DeckTab(
                        deck = deck,
                        pagerState = pagerState,
                        verdicts = verdicts,
                        likedItems = likedItems,
                        vectors = vectors,
                        onSeen = { recordSeen(it) },
                        onLikeToggle = { item ->
                            val on = verdicts[item.id]?.contains("like") != true
                            setFlag(item, "like", on)
                        },
                        onKeep = { setFlag(it, "keep", true) },
                        onRead = { setFlag(it, "read", true) },
                        onReadHere = { readingItemId = it.id },
                        onOpen = { open(it) },
                        onRerank = { deckOrder = buildDeck(verdicts) },
                    )

                    1 -> KeptTab(
                        kept = kept,
                        onOpen = { open(it) },
                        onReadHere = { readingItemId = it.id },
                        onRemove = { setFlag(it, "keep", false) },
                        onShare = { shareOne(it) },
                    )

                    else -> SearchTab(
                        query = query,
                        onQuery = { query = it },
                        results = if (query.isBlank()) emptyList() else items.filter { item ->
                            val q = query.lowercase()
                            item.title.lowercase().contains(q) ||
                                item.summary.lowercase().contains(q) ||
                                item.source.lowercase().contains(q)
                        }.sortedByDescending { it.quality }.take(50),
                        verdicts = verdicts,
                        onOpen = { open(it) },
                        onReadHere = { readingItemId = it.id },
                        onKeep = { setFlag(it, "keep", true) },
                    )
                }
            }
        }

        // Quiet fade overlay for the in-app reader
        AnimatedVisibility(
            visible = readingItem != null,
            enter = fadeIn(animationSpec = tween(durationMillis = 170)),
            exit = fadeOut(animationSpec = tween(durationMillis = 140)),
        ) {
            readingItem?.let { currentItem ->
                val isKept = verdicts[currentItem.id]?.contains("keep") == true
                val isLiked = verdicts[currentItem.id]?.contains("like") == true
                ReaderScreen(
                    item = currentItem,
                    isKept = isKept,
                    isLiked = isLiked,
                    onClose = { readingItemId = null },
                    onOpenUrl = { openUrl(it) },
                    onKeepToggle = { setFlag(currentItem, "keep", !isKept) },
                    onMarkRead = { setFlag(currentItem, "read", true) },
                    onShare = { shareOne(currentItem) },
                )
            }
        }
    }
}

@Composable
private fun EditorialTabBar(
    selectedTab: Int,
    keptCount: Int,
    onSelect: (Int) -> Unit,
) {
    val extras = LocalPaperExtras.current
    val labels = listOf(
        "DECK",
        if (keptCount > 0) "KEPT ($keptCount)" else "KEPT",
        "SEARCH",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        labels.forEachIndexed { idx, label ->
            val selected = selectedTab == idx
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSelect(idx) }
                    .padding(top = 11.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFeatureSettings = "tnum",
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = if (selected) MaterialTheme.colorScheme.onBackground else extras.mutedInk,
                )
                Spacer(Modifier.height(9.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.55f)
                        .height(1.75.dp)
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.background
                        )
                )
            }
        }
    }
}

// ---------- Deck Tab ----------

@Composable
fun DeckTab(
    deck: List<Item>,
    pagerState: PagerState,
    verdicts: Map<String, Set<String>>,
    likedItems: List<Item>,
    vectors: Map<String, Map<String, Int>>,
    onSeen: (Item) -> Unit,
    onLikeToggle: (Item) -> Unit,
    onKeep: (Item) -> Unit,
    onRead: (Item) -> Unit,
    onReadHere: (Item) -> Unit,
    onOpen: (Item) -> Unit,
    onRerank: () -> Unit,
) {
    val extras = LocalPaperExtras.current
    if (deck.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 40.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(modifier = Modifier.widthIn(max = 520.dp)) {
                Text(
                    text = "You’re caught up.",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Everything in this edition has been read or kept. Refresh for newer papers, or revisit your reading list in Kept.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = extras.mutedInk,
                )
                Spacer(Modifier.height(20.dp))
                OutlinedButton(
                    onClick = onRerank,
                    border = BorderStroke(0.75.dp, extras.hairline),
                    shape = RoundedCornerShape(4.dp),
                ) {
                    Text("Rebuild deck", color = MaterialTheme.colorScheme.onBackground)
                }
            }
        }
        return
    }

    LaunchedEffect(pagerState.currentPage, deck) {
        if (pagerState.currentPage > deck.lastIndex && deck.isNotEmpty()) {
            pagerState.scrollToPage(deck.lastIndex)
        }
        deck.getOrNull(pagerState.currentPage)?.let { onSeen(it) }
    }

    val current = deck.getOrNull(pagerState.currentPage) ?: deck.first()

    Column(modifier = Modifier.fillMaxSize()) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) { page ->
            val item = deck[page]
            DeckCard(
                item = item,
                liked = verdicts[item.id]?.contains("like") == true,
                boost = tasteBoost(item, likedItems, vectors),
                position = page + 1,
                total = deck.size,
                onDoubleTap = { onLikeToggle(item) },
                onReadHere = { onReadHere(item) },
            )
        }

        // Quiet bottom reading & triage dock
        HorizontalDivider(thickness = 0.75.dp, color = extras.hairline)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(extras.barSurface)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = { onRead(current) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "Read ✓",
                        style = MaterialTheme.typography.labelLarge,
                        color = extras.mutedInk,
                    )
                }

                Button(
                    onClick = { onReadHere(current) },
                    shape = RoundedCornerShape(4.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    elevation = ButtonDefaults.buttonElevation(
                        defaultElevation = 0.dp,
                        pressedElevation = 0.dp,
                    ),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = "Read here",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }

                TextButton(
                    onClick = { onOpen(current) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "Open ↗",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }

                OutlinedButton(
                    onClick = { onKeep(current) },
                    shape = RoundedCornerShape(4.dp),
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "Keep",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            Spacer(Modifier.height(2.dp))

            Text(
                text = if (likedItems.isNotEmpty()) {
                    "RE-RANK WITH MY LIKES (${likedItems.size})"
                } else {
                    "RE-RANK WITH MY LIKES"
                },
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFeatureSettings = "tnum"
                ),
                color = if (likedItems.isNotEmpty()) MaterialTheme.colorScheme.primary else extras.mutedInk,
                modifier = Modifier
                    .clickable(onClick = onRerank)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
fun DeckCard(
    item: Item,
    liked: Boolean,
    boost: Double,
    position: Int,
    total: Int,
    onDoubleTap: () -> Unit,
    onReadHere: () -> Unit,
) {
    val extras = LocalPaperExtras.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(item.id) {
                detectTapGestures(onDoubleTap = { onDoubleTap() })
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp)
        ) {
            // Running header: small-caps metadata on left, folio counter on right
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val leftMeta = buildList {
                    add(item.kind.uppercase())
                    add(item.source.uppercase())
                    if (item.primaryCategory.isNotBlank()) add(item.primaryCategory.uppercase())
                    add(item.displayDate())
                }.joinToString("  ·  ")

                Text(
                    text = leftMeta,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFeatureSettings = "tnum"
                    ),
                    color = extras.mutedInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "$position / $total",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFeatureSettings = "tnum"
                    ),
                    color = extras.mutedInk,
                )
            }

            Spacer(Modifier.height(14.dp))

            // Serif display title
            Text(
                text = item.title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )

            // Quiet italic byline: authors/org for papers, or length cue for blogs
            val byline = remember(item.id) {
                val authors = item.authorByline(maxAuthors = 3)
                if (authors.isNotBlank()) {
                    authors
                } else {
                    val mins = item.estimatedReadMinutes()
                    if (mins != null) "Essay · ~$mins min read" else ""
                }
            }
            if (byline.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = byline,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = SpectralFamily,
                        fontStyle = FontStyle.Italic,
                        fontSize = 14.sp,
                    ),
                    color = extras.mutedInk,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(16.dp))

            // Scholarly marginalia rule band (score, taste boost, liked)
            HorizontalDivider(thickness = 0.5.dp, color = extras.hairline)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row {
                    Text(
                        text = "QUALITY  ",
                        style = MaterialTheme.typography.labelSmall,
                        color = extras.mutedInk,
                        modifier = Modifier.alignByBaseline(),
                    )
                    Text(
                        text = "%.0f".format(item.quality),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.alignByBaseline(),
                    )
                    Text(
                        text = "/100",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFeatureSettings = "tnum"
                        ),
                        color = extras.mutedInk,
                        modifier = Modifier.alignByBaseline(),
                    )
                }

                if (boost >= 1.0) {
                    MarginaliaSeparator()
                    Row {
                        Text(
                            text = "TASTE  ",
                            style = MaterialTheme.typography.labelSmall,
                            color = extras.mutedInk,
                            modifier = Modifier.alignByBaseline(),
                        )
                        Text(
                            text = "+${"%.0f".format(boost)}",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.alignByBaseline(),
                        )
                    }
                }

                if (liked) {
                    MarginaliaSeparator()
                    Text(
                        text = "♥ LIKED",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = extras.hairline)

            Spacer(Modifier.height(18.dp))

            // Abstract / Summary in book-grade serif measure
            if (item.summary.isNotBlank()) {
                Text(
                    text = item.summary,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            } else {
                Text(
                    text = "No summary was supplied in the feed. Tap Read here to fetch the full article.",
                    style = MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic),
                    color = extras.mutedInk,
                    modifier = Modifier.clickable(onClick = onReadHere),
                )
            }

            // Gentle cue when a blog feed summary is a short teaser for a much longer post
            if (item.kind == "blog" && item.summary.length < 360 && item.bodyChars > 1200) {
                Spacer(Modifier.height(10.dp))
                val kChars = max(1, item.bodyChars / 1000)
                Text(
                    text = "Feed excerpt — full post is ~${kChars}k characters. Read here →",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = SpectralFamily,
                        fontStyle = FontStyle.Italic,
                        fontSize = 13.5.sp,
                    ),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable(onClick = onReadHere),
                )
            }

            // Footnotes: "Why it ranked here" + editorial caveats
            val hasFootnotes = item.reasons.isNotEmpty() || boost >= 1.0 || item.flags.isNotEmpty()
            if (hasFootnotes) {
                Spacer(Modifier.height(24.dp))
                // Classic typographic short footnote rule
                Box(
                    modifier = Modifier
                        .width(48.dp)
                        .height(0.75.dp)
                        .background(extras.hairline)
                )
                Spacer(Modifier.height(12.dp))

                if (item.reasons.isNotEmpty() || boost >= 1.0) {
                    Text(
                        text = "WHY IT RANKED HERE",
                        style = MaterialTheme.typography.titleSmall,
                        color = extras.mutedInk,
                    )
                    Spacer(Modifier.height(8.dp))

                    val allReasons = buildList {
                        item.reasons.forEach { add(it to false) }
                        if (boost >= 1.0) add("similar to papers you liked" to true)
                    }
                    allReasons.forEachIndexed { idx, (reason, isTaste) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 4.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                text = "${idx + 1}.",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                color = if (isTaste) MaterialTheme.colorScheme.primary else extras.mutedInk,
                                modifier = Modifier.width(22.dp),
                            )
                            Text(
                                text = reason,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontStyle = if (isTaste) FontStyle.Italic else FontStyle.Normal
                                ),
                                color = if (isTaste) MaterialTheme.colorScheme.primary else extras.mutedInk,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                if (item.flags.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "NOTE  ·  ${item.flags.joinToString(" · ")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = extras.cautionInk,
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
            Text(
                text = "Swipe to turn  ·  Double-tap to like",
                style = MaterialTheme.typography.labelSmall,
                color = extras.mutedInk.copy(alpha = 0.8f),
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun MarginaliaSeparator() {
    val extras = LocalPaperExtras.current
    Box(
        modifier = Modifier
            .width(0.75.dp)
            .height(14.dp)
            .background(extras.hairline)
    )
}

// ---------- Kept Tab ----------

@Composable
fun KeptTab(
    kept: List<Item>,
    onOpen: (Item) -> Unit,
    onReadHere: (Item) -> Unit,
    onRemove: (Item) -> Unit,
    onShare: (Item) -> Unit,
) {
    val extras = LocalPaperExtras.current
    if (kept.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 40.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(modifier = Modifier.widthIn(max = 520.dp)) {
                Text(
                    text = "Reading list is empty.",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Tap Keep on any paper or essay in the Deck, and it will be shelved here for later reading or sharing.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = extras.mutedInk,
                )
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(kept, key = { it.id }) { item ->
            BibliographyEntry(
                item = item,
                onClick = { onOpen(item) },
                actions = {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "READ HERE",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clickable { onReadHere(item) }
                                .padding(vertical = 6.dp, horizontal = 2.dp),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            Text(
                                text = "SHARE",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier
                                    .clickable { onShare(item) }
                                    .padding(vertical = 6.dp),
                            )
                            Text(
                                text = "REMOVE",
                                style = MaterialTheme.typography.labelMedium,
                                color = extras.mutedInk,
                                modifier = Modifier
                                    .clickable { onRemove(item) }
                                    .padding(vertical = 6.dp),
                            )
                        }
                    }
                },
            )
        }
    }
}

// ---------- Search Tab ----------

@Composable
fun SearchTab(
    query: String,
    onQuery: (String) -> Unit,
    results: List<Item>,
    verdicts: Map<String, Set<String>>,
    onOpen: (Item) -> Unit,
    onReadHere: (Item) -> Unit,
    onKeep: (Item) -> Unit,
) {
    val extras = LocalPaperExtras.current
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = onQuery,
                placeholder = {
                    Text(
                        text = "Search titles, abstracts, sources…",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = SpectralFamily,
                            fontStyle = FontStyle.Italic,
                            fontSize = 15.sp,
                        ),
                        color = extras.mutedInk,
                    )
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onBackground,
                ),
                shape = RoundedCornerShape(4.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = extras.hairline,
                    focusedContainerColor = MaterialTheme.colorScheme.background,
                    unfocusedContainerColor = MaterialTheme.colorScheme.background,
                    cursorColor = MaterialTheme.colorScheme.primary,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            if (query.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "${results.size} MATCH${if (results.size == 1) "" else "ES"}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFeatureSettings = "tnum"
                    ),
                    color = extras.mutedInk,
                )
            }
        }

        HorizontalDivider(thickness = 0.75.dp, color = extras.hairline)

        if (query.isBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 32.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Text(
                    text = "Search across titles, abstracts, and publication sources in the current edition.",
                    style = MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic),
                    color = extras.mutedInk,
                    modifier = Modifier.widthIn(max = 520.dp),
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                items(results, key = { it.id }) { item ->
                    val alreadyKept = verdicts[item.id]?.contains("keep") == true
                    BibliographyEntry(
                        item = item,
                        onClick = { onOpen(item) },
                        actions = {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "READ HERE",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clickable { onReadHere(item) }
                                        .padding(vertical = 6.dp),
                                )
                                Text(
                                    text = if (alreadyKept) "KEPT ✓" else "KEEP",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (alreadyKept) extras.mutedInk else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clickable(enabled = !alreadyKept) { onKeep(item) }
                                        .padding(vertical = 6.dp),
                                )
                            }
                        },
                    )
                }
            }
        }
    }
}

// ---------- Shared Scholarly Bibliography List Row ----------

@Composable
private fun BibliographyEntry(
    item: Item,
    onClick: () -> Unit,
    actions: @Composable () -> Unit,
) {
    val extras = LocalPaperExtras.current
    Column(
        modifier = Modifier
            .widthIn(max = 640.dp)
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${item.kind.uppercase()}  ·  ${item.source.uppercase()}  ·  ${item.displayDate()}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFeatureSettings = "tnum"
                    ),
                    color = extras.mutedInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "${"%.0f".format(item.quality)}/100",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFeatureSettings = "tnum"
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }

            Spacer(Modifier.height(6.dp))

            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )

            if (item.summary.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = item.summary,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = SpectralFamily,
                        fontSize = 14.5.sp,
                        lineHeight = 21.sp,
                    ),
                    color = extras.mutedInk,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(10.dp))
            actions()
        }
        HorizontalDivider(
            thickness = 0.75.dp,
            color = extras.hairline,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
    }
}
