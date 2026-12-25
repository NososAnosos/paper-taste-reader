package com.kbird.papertaste

import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReaderScreen(
    item: Item,
    isKept: Boolean,
    isLiked: Boolean,
    onClose: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onKeepToggle: () -> Unit,
    onMarkRead: () -> Unit,
    onShare: () -> Unit,
) {
    BackHandler(onBack = onClose)

    val ctx = LocalContext.current
    val handler = remember { Handler(Looper.getMainLooper()) }
    val extras = LocalPaperExtras.current
    val scrollState = rememberScrollState()

    var document by remember(item.id) { mutableStateOf<ReaderDocument?>(null) }
    var loading by remember(item.id) { mutableStateOf(true) }
    var reloadNonce by remember(item.id) { mutableStateOf(0) }

    LaunchedEffect(item.id, reloadNonce) {
        loading = true
        val force = reloadNonce > 0
        Thread {
            val loaded = ArticleReader.loadOrFetch(ctx, item, forceRefresh = force)
            handler.post {
                document = loaded
                loading = false
            }
        }.start()
    }

    val scrollProgress = if (scrollState.maxValue > 0) {
        (scrollState.value.toFloat() / scrollState.maxValue.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
        ) {
            // Quiet scholarly reader bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onClose) {
                    Text(
                        text = "← Back",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = item.source.uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = extras.mutedInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onKeepToggle) {
                    Text(
                        text = if (isKept) "Kept" else "Keep",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isKept) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                    )
                }
                TextButton(onClick = { onOpenUrl(item.url) }) {
                    Text(
                        text = "Open ↗",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            // Hairline rule with quiet reading-progress hairline overlay
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.5.dp)
                    .background(extras.hairline)
            ) {
                if (loading) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = extras.hairline,
                    )
                } else if (scrollProgress > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(scrollProgress)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
            }

            // Scrollable reading column with comfortable book measure
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .padding(horizontal = 24.dp, vertical = 22.dp)
                ) {
                    // Issue/source running metadata
                    val estMinutes = document?.let { max(1, it.charCount / 1200) }
                        ?: item.estimatedReadMinutes()
                    val headerMeta = buildList {
                        add(item.kind.uppercase())
                        add(item.source.uppercase())
                        if (item.primaryCategory.isNotBlank()) add(item.primaryCategory.uppercase())
                        add(item.displayDate())
                        if (estMinutes != null) add("~$estMinutes MIN")
                    }.joinToString("  ·  ")

                    Text(
                        text = headerMeta,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFeatureSettings = "tnum"
                        ),
                        color = extras.mutedInk,
                    )

                    Spacer(Modifier.height(12.dp))

                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )

                    // Authors & publication venue / comment
                    val byline = item.authorByline(maxAuthors = 6)
                    if (byline.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = byline,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = SpectralFamily,
                                fontStyle = FontStyle.Italic,
                                fontSize = 14.5.sp,
                            ),
                            color = extras.mutedInk,
                        )
                    }
                    if (item.comment.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = item.comment,
                            style = MaterialTheme.typography.bodySmall,
                            color = extras.mutedInk,
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    // Canonical attribution link + provenance note
                    val displayHost = remember(item.url) {
                        runCatching {
                            val u = Uri.parse(item.url)
                            val host = (u.host ?: "").removePrefix("www.")
                            val path = (u.path ?: "").trimEnd('/')
                            if (host.isNotEmpty()) host + path else item.url
                        }.getOrDefault(item.url)
                    }
                    Text(
                        text = "$displayHost ↗",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = EditorialMono,
                            fontSize = 11.5.sp,
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable { onOpenUrl(item.url) },
                    )

                    document?.let { doc ->
                        Spacer(Modifier.height(4.dp))
                        val provenance = buildString {
                            append(
                                when (doc.source) {
                                    ExtractionSource.ARXIV_HTML -> "Full text from arXiv HTML"
                                    ExtractionSource.ARXIV_ABSTRACT -> "Abstract view"
                                    ExtractionSource.BLOG_ARTICLE -> "Reader edition"
                                    ExtractionSource.FEED_FALLBACK -> "Feed summary"
                                }
                            )
                            if (doc.fromCache) append(" · cached on device")
                            if (isLiked) append(" · ♥ liked")
                        }
                        Text(
                            text = provenance,
                            style = MaterialTheme.typography.labelSmall,
                            color = extras.mutedInk,
                        )
                    }

                    // Companion paper resources (PDF, GitHub, Project page) when present in feed
                    val links = remember(item.id) {
                        buildList {
                            if (item.pdfUrl.isNotBlank()) add("PDF ↗" to item.pdfUrl)
                            if (item.hfGithub.isNotBlank()) add("Code ↗" to item.hfGithub)
                            if (item.hfProjectPage.isNotBlank()) add("Project ↗" to item.hfProjectPage)
                        }
                    }
                    if (links.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            for ((label, url) in links) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .border(
                                            width = 0.75.dp,
                                            color = extras.hairline,
                                            shape = RoundedCornerShape(3.dp),
                                        )
                                        .clickable { onOpenUrl(url) }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(18.dp))
                    HorizontalDivider(thickness = 0.75.dp, color = extras.hairline)
                    Spacer(Modifier.height(20.dp))

                    if (loading && document == null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp),
                            horizontalAlignment = Alignment.Start,
                        ) {
                            Text(
                                text = if (item.kind == "paper") {
                                    "Fetching arXiv HTML edition…"
                                } else {
                                    "Preparing clean reading edition…"
                                },
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontStyle = FontStyle.Italic
                                ),
                                color = extras.mutedInk,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Fetched on demand and cached locally on this device.",
                                style = MaterialTheme.typography.bodySmall,
                                color = extras.mutedInk,
                            )
                            Spacer(Modifier.height(16.dp))
                            OutlinedButton(
                                onClick = { onOpenUrl(item.url) },
                                border = BorderStroke(0.75.dp, extras.hairline),
                                shape = RoundedCornerShape(4.dp),
                            ) {
                                Text("Open in browser instead ↗")
                            }
                        }
                    } else if (document != null) {
                        val doc = document!!
                        if (!doc.notice.isNullOrBlank()) {
                            ReaderNoticeBox(
                                notice = doc.notice,
                                onOpenBrowser = { onOpenUrl(item.url) },
                                onRetry = { reloadNonce++ },
                                showBrowserAction = doc.source == ExtractionSource.FEED_FALLBACK ||
                                    doc.source == ExtractionSource.ARXIV_ABSTRACT,
                            )
                            Spacer(Modifier.height(20.dp))
                        }

                        for (block in doc.blocks) {
                            ReaderBlockView(block = block)
                        }

                        // End-of-article colophon & triage actions
                        Spacer(Modifier.height(28.dp))
                        HorizontalDivider(thickness = 0.75.dp, color = extras.hairline)
                        Spacer(Modifier.height(16.dp))

                        Text(
                            text = "ORIGINALLY PUBLISHED BY ${item.source.uppercase()} · ${item.displayDate()}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFeatureSettings = "tnum"
                            ),
                            color = extras.mutedInk,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = item.url,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = EditorialMono,
                                fontSize = 11.sp,
                            ),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { onOpenUrl(item.url) },
                        )

                        Spacer(Modifier.height(18.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    onMarkRead()
                                    onClose()
                                },
                                border = BorderStroke(0.75.dp, extras.hairline),
                                shape = RoundedCornerShape(4.dp),
                            ) {
                                Text("Read ✓", color = MaterialTheme.colorScheme.onBackground)
                            }
                            OutlinedButton(
                                onClick = onKeepToggle,
                                border = BorderStroke(
                                    0.75.dp,
                                    if (isKept) MaterialTheme.colorScheme.primary else extras.hairline
                                ),
                                shape = RoundedCornerShape(4.dp),
                            ) {
                                Text(
                                    text = if (isKept) "Kept ✓" else "Keep",
                                    color = if (isKept) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                                )
                            }
                            OutlinedButton(
                                onClick = onShare,
                                border = BorderStroke(0.75.dp, extras.hairline),
                                shape = RoundedCornerShape(4.dp),
                            ) {
                                Text("Share", color = MaterialTheme.colorScheme.onBackground)
                            }
                            TextButton(onClick = { reloadNonce++ }) {
                                Text("Reload", color = extras.mutedInk)
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderNoticeBox(
    notice: String,
    onOpenBrowser: () -> Unit,
    onRetry: () -> Unit,
    showBrowserAction: Boolean,
) {
    val extras = LocalPaperExtras.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(extras.subtleSurface, RoundedCornerShape(4.dp))
            .border(0.75.dp, extras.hairline, RoundedCornerShape(4.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Text(
            text = notice,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (showBrowserAction) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "OPEN IN BROWSER ↗",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clickable(onClick = onOpenBrowser)
                        .padding(vertical = 4.dp),
                )
                Text(
                    text = "RETRY",
                    style = MaterialTheme.typography.labelMedium,
                    color = extras.mutedInk,
                    modifier = Modifier
                        .clickable(onClick = onRetry)
                        .padding(vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun ReaderBlockView(block: ReaderBlock) {
    val extras = LocalPaperExtras.current
    val accent = MaterialTheme.colorScheme.primary
    when (block.kind) {
        BlockKind.HEADING -> {
            Spacer(Modifier.height(18.dp))
            Text(
                text = block.text,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(8.dp))
        }

        BlockKind.SUBHEADING -> {
            Spacer(Modifier.height(14.dp))
            Text(
                text = block.text,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(6.dp))
        }

        BlockKind.PARAGRAPH -> {
            Text(
                text = block.text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(13.dp))
        }

        BlockKind.QUOTE -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .drawBehind {
                        drawLine(
                            color = accent,
                            start = Offset(0f, 4f),
                            end = Offset(0f, size.height - 4f),
                            strokeWidth = 2.dp.toPx(),
                        )
                    }
                    .padding(start = 16.dp, top = 2.dp, bottom = 2.dp)
            ) {
                Text(
                    text = block.text,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontStyle = FontStyle.Italic,
                        fontSize = 15.5.sp,
                        lineHeight = 24.5.sp,
                    ),
                    color = extras.mutedInk,
                )
            }
            Spacer(Modifier.height(12.dp))
        }

        BlockKind.CODE -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .background(extras.subtleSurface, RoundedCornerShape(4.dp))
                    .border(0.75.dp, extras.hairline, RoundedCornerShape(4.dp))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Text(
                    text = block.text,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = EditorialMono,
                        fontSize = 12.5.sp,
                        lineHeight = 19.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(Modifier.height(12.dp))
        }

        BlockKind.LIST_ITEM -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, bottom = 8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = "—",
                    style = MaterialTheme.typography.bodyLarge,
                    color = extras.mutedInk,
                    modifier = Modifier.padding(end = 10.dp),
                )
                Text(
                    text = block.text,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 15.5.sp,
                        lineHeight = 24.5.sp,
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        BlockKind.CAPTION -> {
            Text(
                text = block.text,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = SpectralFamily,
                    fontStyle = FontStyle.Italic,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                ),
                color = extras.mutedInk,
                modifier = Modifier.padding(bottom = 14.dp),
            )
        }
    }
}
