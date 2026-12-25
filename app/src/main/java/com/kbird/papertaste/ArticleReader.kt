package com.kbird.papertaste

import android.content.Context
import android.text.Html
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.math.max

enum class BlockKind {
    HEADING,
    SUBHEADING,
    PARAGRAPH,
    QUOTE,
    CODE,
    LIST_ITEM,
    CAPTION,
}

data class ReaderBlock(
    val kind: BlockKind,
    val text: String,
)

enum class ExtractionSource {
    ARXIV_HTML,
    ARXIV_ABSTRACT,
    BLOG_ARTICLE,
    FEED_FALLBACK,
}

data class ReaderDocument(
    val itemId: String,
    val source: ExtractionSource,
    val canonicalUrl: String,
    val fetchedUrl: String,
    val fetchedAtMs: Long,
    val charCount: Int,
    val notice: String?,
    val blocks: List<ReaderBlock>,
    val fromCache: Boolean = false,
)

/**
 * Plain-Kotlin on-demand reader extraction and disk cache.
 *
 * Strategy:
 * - Never prefetches; only runs when the user explicitly requests in-app reading.
 * - arXiv papers: fetches native `https://arxiv.org/html/<id>` (LaTeXML), strips duplicated
 *   TeX `<annotation>` nodes inside MathML and page chrome, trims giant reference lists, and
 *   falls back cleanly to the structured abstract when arXiv has no HTML edition (404).
 *   ar5iv is intentionally skipped because it lags daily submissions and redirects to `/abs/`.
 * - Blogs: fetches the canonical URL and runs a readability-style extractor (noise removal,
 *   balanced semantic container scoring, link-density filtering, paywall/SPA detection) with
 *   graceful fallback to the feed summary when blocked or script-rendered.
 */
object ArticleReader {

    private const val MAX_BYTES = 1_200_000
    private const val CONNECT_TIMEOUT_MS = 12_000
    private const val READ_TIMEOUT_MS = 18_000
    private const val READER_UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) PaperTasteReader/0.4"

    private fun cacheDir(ctx: Context): File =
        File(ctx.filesDir, "reader_cache").apply { if (!exists()) mkdirs() }

    private fun cacheFile(ctx: Context, itemId: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(itemId.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(24)
        return File(cacheDir(ctx), "$digest.json")
    }

    fun hasCached(ctx: Context, itemId: String): Boolean = cacheFile(ctx, itemId).exists()

    fun loadCached(ctx: Context, itemId: String): ReaderDocument? {
        val f = cacheFile(ctx, itemId)
        if (!f.exists()) return null
        return try {
            val o = JSONObject(f.readText())
            val src = ExtractionSource.valueOf(o.optString("source", ExtractionSource.FEED_FALLBACK.name))
            val arr = o.optJSONArray("blocks") ?: JSONArray()
            val blocks = ArrayList<ReaderBlock>(arr.length())
            for (i in 0 until arr.length()) {
                val b = arr.optJSONObject(i) ?: continue
                val kind = try {
                    BlockKind.valueOf(b.optString("k", BlockKind.PARAGRAPH.name))
                } catch (_: Exception) {
                    BlockKind.PARAGRAPH
                }
                val text = b.optString("t")
                if (text.isNotBlank()) blocks.add(ReaderBlock(kind, text))
            }
            ReaderDocument(
                itemId = o.optString("itemId", itemId),
                source = src,
                canonicalUrl = o.optString("canonicalUrl"),
                fetchedUrl = o.optString("fetchedUrl"),
                fetchedAtMs = o.optLong("fetchedAtMs", 0L),
                charCount = o.optInt("charCount", blocks.sumOf { it.text.length }),
                notice = o.optString("notice").takeIf { it.isNotEmpty() },
                blocks = blocks,
                fromCache = true,
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun saveCached(ctx: Context, doc: ReaderDocument) {
        try {
            val arr = JSONArray()
            for (b in doc.blocks) {
                arr.put(JSONObject().put("k", b.kind.name).put("t", b.text))
            }
            val o = JSONObject()
                .put("itemId", doc.itemId)
                .put("source", doc.source.name)
                .put("canonicalUrl", doc.canonicalUrl)
                .put("fetchedUrl", doc.fetchedUrl)
                .put("fetchedAtMs", doc.fetchedAtMs)
                .put("charCount", doc.charCount)
                .put("notice", doc.notice ?: "")
                .put("blocks", arr)
            cacheFile(ctx, doc.itemId).writeText(o.toString())
        } catch (_: Exception) {
            // Cache write failures are non-fatal.
        }
    }

    fun loadOrFetch(ctx: Context, item: Item, forceRefresh: Boolean = false): ReaderDocument {
        if (!forceRefresh) {
            loadCached(ctx, item.id)?.let { return it }
        }
        val doc = fetchForItem(item)
        // Cache successful extractions (and arXiv abstract fallbacks when 404 is deterministic).
        if (doc.source == ExtractionSource.ARXIV_HTML ||
            doc.source == ExtractionSource.BLOG_ARTICLE ||
            doc.source == ExtractionSource.ARXIV_ABSTRACT
        ) {
            saveCached(ctx, doc)
        }
        return doc
    }

    private fun fetchForItem(item: Item): ReaderDocument {
        val now = System.currentTimeMillis()
        val arxivId = extractArxivId(item)
        if (item.kind == "paper" && arxivId != null) {
            return fetchArxivPaper(item, arxivId, now)
        }
        return fetchBlogArticle(item, now)
    }

    private fun extractArxivId(item: Item): String? {
        if (item.id.startsWith("arxiv:")) return item.id.removePrefix("arxiv:").trim()
        val m = Regex("""arxiv\.org/(?:abs|pdf|html)/([0-9]{4}\.[0-9]{4,5}(?:v\d+)?)""").find(item.url)
        return m?.groupValues?.get(1)
    }

    private data class HttpResult(
        val code: Int,
        val finalUrl: String,
        val contentType: String,
        val body: String,
    )

    private fun httpGetHtml(urlStr: String): HttpResult {
        var current = urlStr
        var redirects = 0
        while (redirects < 5) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", READER_UA)
                setRequestProperty("Accept", "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8")
                setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            }
            val code = conn.responseCode
            if (code in 301..308) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) return HttpResult(code, current, "", "")
                current = URL(URL(current), loc).toString()
                redirects++
                continue
            }
            val ct = conn.contentType ?: ""
            if (code !in 200..299) {
                conn.disconnect()
                return HttpResult(code, current, ct, "")
            }
            val stream = conn.inputStream
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16_384)
            var total = 0
            while (total < MAX_BYTES) {
                val n = stream.read(buf, 0, minOf(buf.size, MAX_BYTES - total))
                if (n <= 0) break
                out.write(buf, 0, n)
                total += n
            }
            stream.close()
            conn.disconnect()
            val charset = Regex("""charset=([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)
                .find(ct)?.groupValues?.get(1)
                ?.let { runCatching { java.nio.charset.Charset.forName(it) }.getOrNull() }
                ?: Charsets.UTF_8
            return HttpResult(code, current, ct, out.toString(charset.name()))
        }
        return HttpResult(310, current, "", "")
    }

    // ---------- arXiv HTML Extraction ----------

    private fun fetchArxivPaper(item: Item, arxivId: String, now: Long): ReaderDocument {
        val htmlUrl = "https://arxiv.org/html/$arxivId"
        val res = try {
            httpGetHtml(htmlUrl)
        } catch (_: Exception) {
            return arxivAbstractFallback(
                item,
                now,
                "Could not reach arXiv right now. Showing the full abstract from the feed."
            )
        }

        if (res.code != 200 || (!res.body.contains("ltx_document") && !res.body.contains("ltx_section"))) {
            val reason = if (res.code == 404) {
                "No HTML edition is published on arXiv for this paper. Showing the full abstract — open the PDF or browser view for the complete text."
            } else {
                "arXiv did not return an HTML edition (HTTP ${res.code}). Showing the full abstract."
            }
            return arxivAbstractFallback(item, now, reason)
        }

        var region = extractBalancedTag(res.body, "article") ?: res.body

        // Trim giant bibliography section at the end so the reader concludes cleanly.
        var trimmedBibliography = false
        val bibIdx = Regex("""<section\b[^>]*class="[^"]*ltx_bibliography[^"]*"[^>]*>""", RegexOption.IGNORE_CASE)
            .find(region)?.range?.first
        if (bibIdx != null && bibIdx > 1000) {
            region = region.substring(0, bibIdx)
            trimmedBibliography = true
        }

        // Strip LaTeXML header/title/author/date boilerplate (we render these in our scholarly header)
        // and remove duplicated raw LaTeX <annotation> inside MathML.
        region = stripArxivChrome(region)
        val blocks = extractStructuredBlocks(region, item.title, isArxiv = true)
        val totalChars = blocks.sumOf { it.text.length }

        if (totalChars < 400) {
            return arxivAbstractFallback(
                item,
                now,
                "This paper’s HTML edition could not be distilled cleanly. Showing the full abstract."
            )
        }

        val notice = buildString {
            if (res.body.length >= MAX_BYTES - 1024) {
                append("Long paper truncated to keep reading responsive; open in browser or PDF for later sections.")
            } else if (trimmedBibliography) {
                append("Rendered from arXiv’s HTML edition (references omitted; equations simplified to inline text).")
            }
        }.ifEmpty { null }

        return ReaderDocument(
            itemId = item.id,
            source = ExtractionSource.ARXIV_HTML,
            canonicalUrl = item.url,
            fetchedUrl = res.finalUrl,
            fetchedAtMs = now,
            charCount = totalChars,
            notice = notice,
            blocks = blocks,
        )
    }

    private fun arxivAbstractFallback(item: Item, now: Long, notice: String): ReaderDocument {
        val blocks = ArrayList<ReaderBlock>()
        if (item.summary.isNotBlank()) {
            blocks.add(ReaderBlock(BlockKind.HEADING, "Abstract"))
            for (para in item.summary.split(Regex("\n\\s*\n"))) {
                val clean = para.trim()
                if (clean.isNotEmpty()) blocks.add(ReaderBlock(BlockKind.PARAGRAPH, clean))
            }
        }
        return ReaderDocument(
            itemId = item.id,
            source = ExtractionSource.ARXIV_ABSTRACT,
            canonicalUrl = item.url,
            fetchedUrl = item.url,
            fetchedAtMs = now,
            charCount = blocks.sumOf { it.text.length },
            notice = notice,
            blocks = blocks,
        )
    }

    // ---------- Blog Readability-Style Extraction ----------

    private fun fetchBlogArticle(item: Item, now: Long): ReaderDocument {
        if (!item.url.startsWith("http://") && !item.url.startsWith("https://")) {
            return feedFallback(
                item,
                now,
                "This feed item does not include a complete URL. Showing the summary from the feed."
            )
        }

        val res = try {
            httpGetHtml(item.url)
        } catch (_: Exception) {
            return feedFallback(
                item,
                now,
                "Could not fetch this article right now. Showing the summary from the feed."
            )
        }

        if (res.code !in 200..299 || res.body.isBlank()) {
            val reason = when (res.code) {
                401, 403 -> "This publisher declined automated fetching (HTTP ${res.code}). Open in browser to read."
                404 -> "This article URL returned 404. Showing the summary from the feed."
                else -> "Could not load this page (HTTP ${res.code}). Open in browser to read."
            }
            return feedFallback(item, now, reason)
        }

        val ctLower = res.contentType.lowercase()
        if (ctLower.isNotEmpty() && !ctLower.contains("html") && !ctLower.contains("xml") && !ctLower.contains("text")) {
            return feedFallback(
                item,
                now,
                "This link points to a non-HTML document ($ctLower). Open in browser to view."
            )
        }

        val paywallHint = Regex(
            """this post is for paid subscribers|subscribe to continue reading|paywall-title|already a paid subscriber""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(res.body)

        val cleanedHtml = stripGlobalNoise(res.body)
        val region = selectBestContainer(cleanedHtml)
        val blocks = extractStructuredBlocks(region, item.title, isArxiv = false)
        val totalChars = blocks.sumOf { it.text.length }

        // Guard against JS-only SPAs (e.g. Databricks), TOC redirects (e.g. red.anthropic.com),
        // or empty shells where we extracted less prose than the feed summary itself.
        val minAcceptable = max(320, (item.summary.length * 0.85).toInt())
        if (totalChars < minAcceptable) {
            val reason = when {
                paywallHint -> "This article appears to be behind a subscriber paywall. Open in browser to read in full."
                else -> "This page is script-rendered or could not be cleanly extracted. Showing the feed summary — open in browser for the full article."
            }
            return feedFallback(item, now, reason)
        }

        val notice = when {
            paywallHint && totalChars < 3500 ->
                "Only the public preview was available; the rest appears subscriber-only. Open in browser for full access."
            res.body.length >= MAX_BYTES - 1024 ->
                "Very long article truncated for smooth reading; open in browser to continue to the end."
            else -> null
        }

        return ReaderDocument(
            itemId = item.id,
            source = ExtractionSource.BLOG_ARTICLE,
            canonicalUrl = item.url,
            fetchedUrl = res.finalUrl,
            fetchedAtMs = now,
            charCount = totalChars,
            notice = notice,
            blocks = blocks,
        )
    }

    private fun feedFallback(item: Item, now: Long, notice: String): ReaderDocument {
        val blocks = ArrayList<ReaderBlock>()
        if (item.summary.isNotBlank()) {
            for (para in item.summary.split(Regex("\n\\s*\n"))) {
                val clean = para.trim()
                if (clean.isNotEmpty()) blocks.add(ReaderBlock(BlockKind.PARAGRAPH, clean))
            }
        }
        return ReaderDocument(
            itemId = item.id,
            source = ExtractionSource.FEED_FALLBACK,
            canonicalUrl = item.url,
            fetchedUrl = item.url,
            fetchedAtMs = now,
            charCount = blocks.sumOf { it.text.length },
            notice = notice,
            blocks = blocks,
        )
    }

    // ---------- HTML Cleaning & Readability Heuristics ----------

    private val COMMENT_RE = Regex("""<!--[\s\S]*?-->""")
    private val NOISE_TAG_RE = Regex(
        """(?is)<(script|style|noscript|svg|iframe|form|nav|header|footer|aside|button|select|template|dialog|audio|video)\b[^>]*>[\s\S]*?</\1>"""
    )
    private val MATH_ANNOTATION_RE = Regex(
        """(?is)<annotation(?:-xml)?\b[^>]*>[\s\S]*?</annotation(?:-xml)?>"""
    )
    private val ARXIV_SKIP_CLASSES = listOf(
        "ltx_title_document",
        "ltx_authors",
        "ltx_dates",
        "ltx_page_navbar",
        "ltx_page_footer",
        "ltx_toc",
        "ltx_tabular",
        "ltx_note_outer",
        "ltx_note_content",
    )
    private val ANCHOR_RE = Regex("""(?is)<a\b[^>]*>([\s\S]*?)</a>""")
    private val TAG_RE = Regex("""<[^>]+>""")
    private val SPACE_RE = Regex("""\s+""")

    private val BOILERPLATE_EXACT = setOf(
        "skip to main content",
        "skip to content",
        "subscribe",
        "sign in",
        "log in",
        "share",
        "view more",
        "read more",
        "related articles",
        "related posts",
        "table of contents",
        "open in app",
        "back to top",
        "copy link",
    )

    private val BOILERPLATE_SUBSTRINGS = listOf(
        "audio playback is not supported",
        "listen distraction-free on substack",
        "cookie preferences",
        "accept all cookies",
        "we use cookies",
        "subscribe to our newsletter",
    )

    private fun stripGlobalNoise(html: String): String {
        var s = COMMENT_RE.replace(html, " ")
        s = MATH_ANNOTATION_RE.replace(s, "")
        // Run noise removal twice for simple nesting (e.g. nav inside header)
        s = NOISE_TAG_RE.replace(s, " ")
        s = NOISE_TAG_RE.replace(s, " ")
        return s
    }

    private fun stripArxivChrome(html: String): String {
        var s = COMMENT_RE.replace(html, " ")
        s = MATH_ANNOTATION_RE.replace(s, "")
        s = NOISE_TAG_RE.replace(s, " ")
        s = removeBalancedElementsByClass(s, ARXIV_SKIP_CLASSES)
        return s
    }

    /**
     * Removes elements (`div`, `h1`, `table`, `nav`, `section`) whose `class` attribute matches any
     * of [classMarkers], balancing nested tags of the same name so nested divs never leak.
     */
    private fun removeBalancedElementsByClass(html: String, classMarkers: List<String>): String {
        val markerPattern = classMarkers.joinToString("|") { Regex.escape(it) }
        val startRe = Regex(
            """<(div|h1|table|nav|section|span)\b[^>]*class="[^"]*(?:$markerPattern)[^"]*"[^>]*>""",
            RegexOption.IGNORE_CASE,
        )
        val sb = StringBuilder(html.length)
        var cursor = 0
        while (cursor < html.length) {
            val m = startRe.find(html, cursor)
            if (m == null) {
                sb.append(html, cursor, html.length)
                break
            }
            sb.append(html, cursor, m.range.first)
            val tag = m.groupValues[1]
            val openRe = Regex("""<${tag}\b[^>]*>""", RegexOption.IGNORE_CASE)
            val closeRe = Regex("""</${tag}\s*>""", RegexOption.IGNORE_CASE)
            var depth = 1
            var pos = m.range.last + 1
            while (depth > 0 && pos < html.length) {
                val nextOpen = openRe.find(html, pos)
                val nextClose = closeRe.find(html, pos)
                if (nextClose == null) {
                    pos = html.length
                    break
                }
                if (nextOpen != null && nextOpen.range.first < nextClose.range.first) {
                    depth++
                    pos = nextOpen.range.last + 1
                } else {
                    depth--
                    pos = nextClose.range.last + 1
                }
            }
            sb.append(' ')
            cursor = pos
        }
        return sb.toString()
    }

    /**
     * Finds the first balanced `<tag ...>...</tag>` region (or the best-scoring one if multiple exist).
     */
    private fun extractAllBalancedTags(html: String, tagName: String): List<String> {
        val openRe = Regex("""<${tagName}\b[^>]*>""", RegexOption.IGNORE_CASE)
        val closeRe = Regex("""</${tagName}\s*>""", RegexOption.IGNORE_CASE)
        val results = ArrayList<String>()
        var searchFrom = 0
        while (searchFrom < html.length && results.size < 8) {
            val firstOpen = openRe.find(html, searchFrom) ?: break
            var depth = 1
            var pos = firstOpen.range.last + 1
            var endIdx = -1
            while (depth > 0 && pos < html.length) {
                val nextOpen = openRe.find(html, pos)
                val nextClose = closeRe.find(html, pos)
                if (nextClose == null) break
                if (nextOpen != null && nextOpen.range.first < nextClose.range.first) {
                    depth++
                    pos = nextOpen.range.last + 1
                } else {
                    depth--
                    if (depth == 0) {
                        endIdx = nextClose.range.first
                    }
                    pos = nextClose.range.last + 1
                }
            }
            if (endIdx > firstOpen.range.last) {
                results.add(html.substring(firstOpen.range.last + 1, endIdx))
                searchFrom = pos
            } else {
                searchFrom = firstOpen.range.last + 1
            }
        }
        return results
    }

    private fun extractBalancedTag(html: String, tagName: String): String? =
        extractAllBalancedTags(html, tagName).maxByOrNull { scoreProseRegion(it) }

    private fun scoreProseRegion(region: String): Double {
        val pMatches = Regex("""(?is)<p\b[^>]*>([\s\S]*?)</p>""").findAll(region)
        var proseChars = 0
        var linkChars = 0
        var pCount = 0
        for (m in pMatches) {
            val inner = m.groupValues[1]
            val plain = cleanInlineText(inner)
            if (plain.length >= 30) {
                proseChars += plain.length
                pCount++
                for (a in ANCHOR_RE.findAll(inner)) {
                    linkChars += cleanInlineText(a.groupValues[1]).length
                }
            }
        }
        if (proseChars == 0) return 0.0
        val linkDensity = (linkChars.toDouble() / proseChars).coerceIn(0.0, 1.0)
        return proseChars * (1.0 - linkDensity * 0.85) + pCount * 15.0
    }

    private fun selectBestContainer(cleanedHtml: String): String {
        val candidates = ArrayList<String>()
        candidates.addAll(extractAllBalancedTags(cleanedHtml, "article"))
        candidates.addAll(extractAllBalancedTags(cleanedHtml, "main"))
        val bestSemantic = candidates.maxByOrNull { scoreProseRegion(it) }
        val semanticScore = bestSemantic?.let { scoreProseRegion(it) } ?: 0.0
        if (bestSemantic != null && semanticScore >= 500.0) {
            return bestSemantic
        }
        val body = extractBalancedTag(cleanedHtml, "body") ?: cleanedHtml
        val bodyScore = scoreProseRegion(body)
        return if (bestSemantic != null && semanticScore >= bodyScore * 0.65 && semanticScore >= 250.0) {
            bestSemantic
        } else {
            body
        }
    }

    private val BLOCK_OPEN_RE = Regex(
        """(?i)<(h[1-4]|p|blockquote|pre|li|figcaption)\b([^>]*)>"""
    )

    private fun extractStructuredBlocks(
        region: String,
        articleTitle: String,
        isArxiv: Boolean,
    ): List<ReaderBlock> {
        val blocks = ArrayList<ReaderBlock>()
        val normalizedTitle = articleTitle.lowercase().replace(SPACE_RE, " ").trim()
        var cursor = 0
        var lastText = ""

        while (cursor < region.length && blocks.size < 600) {
            val m = BLOCK_OPEN_RE.find(region, cursor) ?: break
            val tag = m.groupValues[1].lowercase()
            val attrs = m.groupValues[2].lowercase()
            val contentStart = m.range.last + 1
            val closeRe = Regex("""</${tag}\s*>""", RegexOption.IGNORE_CASE)
            val closeMatch = closeRe.find(region, contentStart)
            if (closeMatch == null) {
                cursor = contentStart
                continue
            }
            val innerHtml = region.substring(contentStart, closeMatch.range.first)
            cursor = closeMatch.range.last + 1

            // Skip hidden or visibly non-article utility blocks.
            if (attrs.contains("display: none") || attrs.contains("display:none") ||
                attrs.contains("aria-hidden=\"true\"") || attrs.contains("sr-only")
            ) {
                continue
            }
            if (!isArxiv && isNoiseClass(attrs)) continue

            val kind = when (tag) {
                "h1", "h2" -> BlockKind.HEADING
                "h3", "h4" -> BlockKind.SUBHEADING
                "blockquote" -> BlockKind.QUOTE
                "pre" -> BlockKind.CODE
                "li" -> BlockKind.LIST_ITEM
                "figcaption" -> BlockKind.CAPTION
                else -> BlockKind.PARAGRAPH
            }

            val text = if (kind == BlockKind.CODE) {
                cleanCodeText(innerHtml)
            } else {
                cleanInlineText(innerHtml)
            }

            if (text.isBlank()) continue
            if ((kind == BlockKind.HEADING || kind == BlockKind.SUBHEADING) &&
                (text.length < 3 || text.all { it.isDigit() || it in "+-.,·• " })
            ) {
                // Skip karma/upvote counters wrapped in heading tags (e.g. Alignment Forum / LessWrong).
                continue
            }
            if (kind == BlockKind.PARAGRAPH && text.length < 25 && !isArxiv) {
                // Short stray fragments in blog chrome (timestamps, button labels, counters).
                continue
            }
            if (kind == BlockKind.LIST_ITEM && text.length < 15) continue

            val lower = text.lowercase()
            if (lower in BOILERPLATE_EXACT) continue
            if (BOILERPLATE_SUBSTRINGS.any { lower.contains(it) }) continue

            // Avoid repeating the article title right at the top of the reader.
            if (blocks.size <= 1 && (kind == BlockKind.HEADING || kind == BlockKind.SUBHEADING) &&
                normalizedTitle.isNotEmpty() &&
                (lower == normalizedTitle || normalizedTitle.contains(lower) && lower.length > 20)
            ) {
                continue
            }

            // Link-density filter to reject nav bars, "related posts" cards, and TOC link clusters.
            if (kind != BlockKind.CODE && !isArxiv) {
                val linkLen = ANCHOR_RE.findAll(innerHtml).sumOf { cleanInlineText(it.groupValues[1]).length }
                val density = linkLen.toDouble() / max(1, text.length)
                if (density > 0.72 && text.length < 180) continue
                if (kind == BlockKind.LIST_ITEM && density > 0.85 && text.length < 240) continue
            }

            if (text == lastText) continue
            lastText = text
            blocks.add(ReaderBlock(kind, text))
        }

        return blocks
    }

    private fun isNoiseClass(attrs: String): Boolean {
        val markers = listOf(
            "breadcrumb", "share", "social", "subscribe", "newsletter", "cookie",
            "sidebar", "related", "promo", "banner", "modal", "popup", "comment",
            "paywall", "nav", "menu", "footer", "author-bio", "toc"
        )
        return markers.any { attrs.contains(it) }
    }

    private fun cleanInlineText(htmlFragment: String): String {
        // Insert spaces around line-breaks and tags so words don't glue together.
        val withBreaks = htmlFragment
            .replace(Regex("""(?i)<br\s*/?>"""), " ")
            .replace(Regex("""(?i)</(?:p|div|li|tr|td|th)>"""), " ")
        val stripped = TAG_RE.replace(withBreaks, "")
        val decoded = decodeEntities(stripped)
        return SPACE_RE.replace(decoded, " ")
            .replace(" ,", ",")
            .replace(" .", ".")
            .replace(" ;", ";")
            .replace(" :", ":")
            .trim()
    }

    private fun cleanCodeText(htmlFragment: String): String {
        val stripped = TAG_RE.replace(htmlFragment, "")
        return decodeEntities(stripped).trim('\n', '\r')
    }

    private fun decodeEntities(text: String): String {
        if (!text.contains('&')) return text
        return try {
            Html.fromHtml(text, Html.FROM_HTML_MODE_LEGACY).toString()
        } catch (_: Exception) {
            text.replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&nbsp;", " ")
        }
    }
}
