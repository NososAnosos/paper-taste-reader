# Build Notes — Paper Taste Reader v0.4.0

## Summary of Changes

- **Version bump:** `app/build.gradle.kts` updated to `versionName = "0.4.0"`, `versionCode = 6` (`com.kbird.papertaste` unchanged, zero new third-party dependencies added).
- **Scholarly Theme & Typography (`Theme.kt`, `app/src/main/res/font/`):**
  - Bundled 4 static cuts of **Spectral** (Regular, Italic, Medium, SemiBold — SIL OFL 1.1, license included at `app/src/main/assets/licenses/SPECTRAL-OFL.txt`, ~1.05 MB total) for display titles, section headings, and long-form reading prose, paired with system sans-serif for letterspaced uppercase metadata labels and monospace for code/URLs. Tabular numerals (`tnum`) are applied to scores, dates, and counters.
  - Added full Material 3 `lightColorScheme` ("archival paper": `#F8F5EE` warm off-white, `#1C1B18` charcoal ink, `#155B5E` deep verdigris teal accent) and `darkColorScheme` ("quiet reading room": `#141615` warm dark charcoal, `#E8E3D8` parchment ink, `#62A6A9` muted teal accent), following system dark mode via `isSystemInDarkTheme()` with edge-to-edge system bar tinting via `enableEdgeToEdge()` and `WindowCompat`.
- **UI Redesign (`MainActivity.kt`):**
  - Replaced default Material chrome, elevated cards, and bold score badges with hairline rules, generous margins, a constrained reading measure (`max = 640.dp`), a quiet masthead + editorial tab bar (`DECK`, `KEPT`, `SEARCH`), marginalia score/taste/liked strips, numbered footnotes with a classic short rule for *"Why it ranked here"*, and muted ochre notes for editorial flags.
  - Enriched JSONL parsing (backward-compatible with existing fields) to surface optional metadata already present in the feed (`authors`, `comment`, `primary_category`, `body_chars`, `pdf`, `hf.github`, `hf.project_page`, `hf.org`) without modifying the feed format, verdict semantics, or ranking math (`quality * 0.5^(ageDays/10) + tasteBoost`).
  - Added `rememberSaveable` for active tab, search query, and active reader item ID so light/dark mode switches and rotations preserve state.
  - Preserved all existing functionality: `HorizontalPager` deck navigation surviving tab switches, double-tap Like toggle, `Read ✓`, `Open ↗`, `Keep`, `Re-rank with my likes`, Kept tab (`Read here`, `Share`, `Remove`, tap opens), Search tab (`Read here`, `Keep`, tap opens), top-bar `Refresh` and `Share picks` rich HTML export, verdict/history persistence and v0.1 verdict migration.
- **In-App Reader & On-Device Cache (`ArticleReader.kt`, `ReaderScreen.kt`):**
  - Added a `"Read here"` affordance on Deck cards (plus Kept and Search entries) opening a full-screen scholarly reader view with system Back support, reading progress hairline, canonical URL + attribution header, companion paper links (`PDF ↗`, `Code ↗`, `Project ↗`), and end-of-article triage actions (`Read ✓`, `Keep`, `Share`, `Reload`).
  - Plain-Kotlin HTML extractor + structured block renderer (`HEADING`, `SUBHEADING`, `PARAGRAPH`, `QUOTE`, `CODE`, `LIST_ITEM`, `CAPTION`) with zero new dependencies.
  - Fetches strictly on user action (never prefetched) and caches extracted documents per item ID under `filesDir/reader_cache/` as JSON.

---

## In-App Reading Investigation (Per Source Type)

Empirical probing was run against the bundled 835-item snapshot (`app/src/main/assets/items.jsonl`) and live URLs across 33 distinct blog sources and 28 arXiv papers, plus inspection of `~/Projects/paper-taste/papertaste/`.

1. **arXiv papers (`kind == "paper"`, 770 of 835 items):**
   - **Native `https://arxiv.org/html/<id>` (LaTeXML):** Returned HTTP 200 with clean structured `ltx_document` HTML on **27 of 28 tested recent papers (~96%)**. `<article>` cleanly isolates paper content from arXiv's error-reporting dialog. Crucially, LaTeXML embeds raw TeX inside `<annotation encoding="application/x-tex">` inside every `<math>` element; stripping `<annotation>`/`<annotation-xml>` leaves clean MathML Unicode text without duplicating raw LaTeX. Stripping balanced `ltx_authors`, `ltx_tabular`, `ltx_note_outer`, and trimming `ltx_bibliography` yields clean, readable sections.
   - **Rejected: `ar5iv.labs.arxiv.org/html/<id>`:** Tested on 8 recent papers plus a paper that returned 404 on `arxiv.org/html/` (`2612.35476`). In all cases, ar5iv lagged daily submissions and silently HTTP-redirected back to `https://arxiv.org/abs/<id>`. Rejected to avoid wasted network round-trips.
   - **Fallback:** For the ~4% of papers without an arXiv HTML edition (HTTP 404) or offline failures, the reader displays the complete abstract (already un-truncated in the JSONL) along with authors, venue/page comment, PDF/GitHub/project links, and an explicit `"Open in browser"` action.

2. **Lab blogs & upstream pipeline (`kind == "blog"`, 65 of 835 items):**
   - **Upstream pipeline check (`~/Projects/paper-taste/papertaste/pipeline.py`):** Confirmed that `fetch.py` fetches full blog bodies (`body_text[:20000]`) to score `rigor`, `depth`, and `body_chars`, and then `pipeline.py` explicitly removes `body_text` via `DROP_FIELDS = ("body_text",)` before publishing `data/items/*.jsonl`. Consequently, JSONL blog summaries are frequently 1–2 sentence `<meta name="description">` teasers (median 160 chars; Hugging Face blog entries even have 0-char summaries while `body_chars` is ~14k).
   - **Direct HTML readability extraction:** Across 33 distinct blog sources probed, the vast majority return HTTP 200 with full static prose (Anthropic Research, OpenAI, BAIR, Liquid AI, Google DeepMind, Google Research, Thinking Machines, METR, Simon Willison, AI Alignment Forum, vLLM, Hugging Face, Amazon Science, IBM Research, Mistral AI, Fireworks AI, Together AI, Salesforce, Apple ML, MIT News, Dwarkesh, Redwood, Epoch AI, Eric Jang, Yi Tay, Mozilla.ai, Databricks).
   - **Important edge cases handled:**
     - Several high-value sources (**METR, Simon Willison, AI Alignment Forum, Epoch AI**) do not wrap prose in `<article>` or `<main>`, so the extractor scores balanced `<article>`/`<main>` candidates and falls back to prose-density extraction over `<body>`.
     - **Databricks** places >600 KB of inline assets before the article body; raising the read cap to 1.2 MB extracted 75 clean blocks (11k chars).
     - **Paywalled Substack posts** (e.g., *Ahead of AI*) are detected via paywall markers and show the public preview with a clear notice + `"Open in browser"` action.
     - **Index/TOC redirects** (e.g., `red.anthropic.com/research/oss-scanner-dec-2026` serving a link-dense TOC) and **upvote counters in heading tags** (AI Alignment Forum `<h1>69</h1>`) are caught by link-density and numeric-heading filters, falling back cleanly to the feed summary when extracted prose is thinner than the summary.
     - **Malformed/relative feed URLs** (e.g., Sakana AI's `/dena-marlin/`) are guarded so neither the reader nor the browser intent crashes.
   - **Rejected: Embedded `WebView`:** Rejected because a WebView breaks visual continuity (flash of white in dark mode, cookie walls, inconsistent typography, trackers, heavy memory footprint) and loses the calm, scholarly journal reading experience.

---

## Verification

- **Gradle build:** `~/opt/gradle-8.10.2/bin/gradle assembleDebug` — **BUILD SUCCESSFUL** with zero warnings or errors (`app/build/outputs/apk/debug/app-debug.apk`, 11 MB).
- **Live extraction validation:** Verified the exact extraction pipeline against 9 live URLs spanning arXiv HTML, static lab blogs, non-`<article>` blogs (METR, Simon Willison, AI Alignment Forum), large-head pages (Databricks), and paywalled Substack posts (Ahead of AI).
- **Device smoke check:** Installed the `0.4.0` APK onto the connected Pixel 11 (`192.168.1.9:36189`), launched `com.kbird.papertaste/.MainActivity`, toggled system night mode (`cmd uimode night yes` / `no`), and verified via `pidof` + `logcat` that the process remained alive with zero crashes or exceptions.

---

## Compromises & Known Limitations

- **Visual screenshot capture on device:** The connected Pixel 11 was screen-locked, so `screencap` returned blank frames; layout verification relied on careful Compose sizing/inset review, baseline compilation, and live process/config-change checks rather than on-device screenshot inspection.
- **Plain-Kotlin HTML extraction vs. DOM parser:** To respect the no-new-dependencies rule, extraction uses regex + balanced-tag scanning instead of `jsoup`. It handles the tested sources cleanly, though deeply irregular third-party HTML or pure client-side JS SPAs will fall back to the feed summary with an `"Open in browser ↗"` prompt.
- **arXiv equations, tables, and figures:** Inline math renders as simplified MathML Unicode text (better than raw LaTeX duplication, but multi-line displayed equations and dense `ltx_tabular` benchmark tables are simplified/omitted, and images are not yet loaded inline). Readers needing full figures or dense equation blocks can tap `PDF ↗` or `Open ↗` from the reader header.
