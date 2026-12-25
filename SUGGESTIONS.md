# Suggestions for Paper Taste Reader

A ranked, opinionated roadmap for where to take this app next — grounded in the actual `paper-taste` feed schema, the upstream scoring pipeline, and the verdict/history data already accumulating on the device.

---

## 1. Turn the verdict + history log into a real two-sided taste model (and fix the quiet TF-IDF blind spots)

Right now the taste layer is an unnormalized term-count cosine over only **liked** items (`40.0 * avg(top 3 sims)` capped at `+15`). That is charmingly simple, and it leaves almost all of the signal the reader is already collecting on the table:

- **Use `history.json` + `read` + `keep` as implicit and explicit labels, not just `like`.** You already record every card shown in `history.json`, plus `like`, `keep`, and `read`. Right now a paper you swiped past and marked `read` (without liking or keeping) has zero negative weight, and a paper you `keep` has zero positive weight unless you also double-tapped it. Treat `like` (+1.0) and `keep` (+0.7) as positive examples, and **seen-and-marked-read-without-keep-or-like** (or swiped past quickly) as soft negatives (-0.25). A tiny Rocchio prototype vector (`posCentroid - 0.35 * negCentroid`) in plain Kotlin takes 30 lines of code and stops one over-broad liked paper (say, a survey on "agents") from flooding the deck with every agent paper on arXiv.
- **Upgrade raw term counts to TF-IDF + bigrams (matching `papertaste/text.py`).** In the current app, common ML vocabulary like `"agent"`, `"benchmark"`, `"training"`, `"performance"`, `"reasoning"` is not in `STOPWORDS`, so two unrelated papers that both mention `"benchmark"` and `"training"` get an artificial taste boost. Computing corpus IDF across the loaded feed (and adding adjacent word bigrams like `speculative_decoding`, `mechanistic_interpretability`, `analog_ic`) immediately sharpens similarity from topic-blurry to method-specific.
- **Learn preferences over structured feed features, not just words.** Every item already carries `signals` (`rigor`, `artifacts`, `hype`, `depth`, `source`, `community`, `authors`, `novelty`), `primary_category`, `source`, and `tier`. After ~15–20 verdicts, a simple ridge-regularized linear model (or even per-signal mean difference between liked/kept vs. skipped items) can learn *how* you judge papers — e.g., "this reader systematically prefers high `rigor` + `artifacts` over high `community` hype, loves `cs.RO` and Tier-1 lab blogs, and skips `survey/position piece`." Even better: surface that learned profile transparently in a quiet "Your Taste" footnote ("You lean toward mechanistic analysis, released code, and Tier-1 lab blogs").
- **Decay old likes slowly and expose "Why this boost?"** Right now the footnote only says *"similar to papers you liked."* Showing the actual anchor paper (*"similar to BeyondDRC, CoSiT"*) turns the recommendation into something verifiable and lets you unlike a stale paper if it starts skewing your deck.

---

## 2. Expose the rich feed data the app is currently ignoring

Inspecting the bundled `items.jsonl` (835 items) shows that the app currently uses less than half of what `paper-taste` already computes and ships:

- **The 7-axis `signals` breakdown (`rigor`, `artifacts`, `hype`, `depth`, `source`, `community`, `authors`, `novelty`).** Two papers can both score `55/100` for completely different reasons: one because it has ablations, controlled experiments, and released code (`rigor 0.48, artifacts 1.0, community 0.0`), and another because it went viral on X/HN with thin methodology (`rigor 0.10, community 0.93`). A whisper-quiet 1-line inline marginalia breakdown (or expandable tap on the `QUALITY 55/100` band) showing the 3–4 dominant axes as tiny hairline bars makes the score *legible* instead of opaque.
- **`flags` as an optional filter, not just a footnote.** The feed already flags `near-duplicate of a recent item (sim 0.81)`, `crowded topic`, `survey/position piece`, and `hype: groundbreaking, unprecedented`. Adding a quiet toggle in the Deck header ("Hide near-duplicates" or "Suppress crowded topics") directly enforces `TASTE.md`'s rule: *"In a crowded topic, recommend the best paper, not all of them."*
- **Kind, category, and source-tier lenses.** With 770 arXiv papers and 65 blog posts in a 3-day snapshot, blogs are under 8% of the deck — and Tier-1 lab research posts (Anthropic Research, METR, Thinking Machines, Epoch AI, Lilian Weng) are the highest-signal items per minute of reading time. A calm single-tap lens row (`All` · `Essays` · `Papers` · `Code released`) lets a reader spend 10 minutes reading just lab blogs over coffee without digging through 40 arXiv preprints.
- **Unwire the dead `HistoryTab` or bring it back as a real Archive.** Notice `MainActivity.kt` previously had a complete `HistoryTab` composable and `history.json` persistence, yet no tab wired to it. Rather than adding a 4th primary tab (which crowds the masthead), add an **Archive / Recently Seen** entry inside Search (shown when the search box is empty!) so you can immediately recover a paper you accidentally marked `Read ✓` or swiped past yesterday.
- **One-tap Undo for `Read ✓` and `Keep`.** Right now `Read ✓` removes the card permanently from the deck with no undo. A quiet 3-second bottom hairline strip ("Marked read · Undo") eliminates the single sharpest UX anxiety in any triage deck.

---

## 3. In-app reading, v2: figures, clean math, and a real DOM parser

Our plain-Kotlin extractor in `0.4.0` already handles ~96% of fresh arXiv papers via `arxiv.org/html/` and ~80–85% of lab/research blogs cleanly with zero dependencies. If you want to push in-app reading from "clean and reliable" to *genuinely superior to mobile Safari/Chrome*:

- **Add `org.jsoup:jsoup` (only ~440 KB, MIT license) if you ever want full Readability parity.** Plain regex + balanced-tag scanning works surprisingly well, but it cannot safely score arbitrary nested `<div>` trees without risking fragile edge cases (e.g., sites that put paragraphs in `<div>`s or interleave inline footnote drawers). `jsoup` is the one dependency I would genuinely argue for here: zero transitive dependencies, battle-tested HTML5 tree construction, and it enables real Mozilla-Readability-style ancestor scoring plus clean removal of `class`/`id` boilerplate subtrees.
- **Render figures and tables selectively (opt-in or lightweight inline thumbnails).** Research papers and lab blogs (especially Transformer Circuits, Thinking Machines, BAIR, and arXiv HTML) carry half their insight in Figure 1 and Table 1. Extracting `<figure>` image URLs (resolving relative `src` against `arxiv.org/html/<id>/` or the blog host) and letting the reader tap a quiet `"Show figure 1"` placeholder (or loading with a lightweight image loader) preserves bandwidth etiquette while unlocking the visual argument of the paper.
- **Better inline math legibility on arXiv HTML.** Stripping `<annotation encoding="application/x-tex">` keeps MathML text clean and prevents raw LaTeX duplication, but complex multi-level fractions and subscripts collapse onto one line in plain `Text`. Converting `<msup>`/`<msub>` to Unicode superscripts/subscripts (`xᵢ`, `O(n²)`) inside the HTML walker is ~40 lines of pure Kotlin and makes 80% of inline ML notation dramatically more readable without needing a WebView or KaTeX.
- **Keep `body_text` out of the GitHub JSONL, or publish a separate `excerpts` branch — don't bloat `data/items/`.** We checked `papertaste/pipeline.py` and confirmed `DROP_FIELDS = ("body_text",)` intentionally strips full blog text before writing `data/items/*.jsonl`. That is the right call for repo hygiene and publisher etiquette: keeping on-demand fetching + on-device `reader_cache` in the Android app respects original sites and avoids turning a 600 KB daily feed into a 15 MB scrape mirror. The one small upstream fix worth making in `paper-taste`: normalize relative RSS `<link>` values like Sakana AI's `/dena-marlin/` with `urllib.parse.urljoin(src["url"], link)` in `fetch_feed()`.

---

## 4. Close the loop with `TASTE.md` (the second-pass rubric) and local research workflows

`paper-taste` was designed as a two-pass system: heuristic score first, then `TASTE.md` deep judgement ("Is there a real, falsifiable claim? Is the evidence proportionate?"). Right now the mobile app only participates in pass 1:

- **Quick structured annotations on Kept papers.** When you tap `Keep` (or finish reading in-app), allow an optional 1-line margin note ("check Sec 3.2 ablation", "relevant to eval harness") saved alongside `verdicts.json`. Include those notes in `Share picks` HTML and Markdown export.
- **Export verdicts + notes as a portable JSON / Markdown digest back to your desktop.** Your mobile reading sessions (likes, keeps, reads, margin notes) are high-signal curation data that `paper-taste`'s CLI (`recommend.py` / `AGENTS.md`) could consume directly! A simple `"Export taste profile (JSON)"` action via Android's share sheet lets you drop `verdicts.json` into `~/Projects/paper-taste` so your desktop agent learns from what you actually liked on your phone.
- **Fix the `verdicts.json` + Refresh staleness window.** Right now `fetchLatestFeed()` grabs only the newest **3 daily JSONL files** (~3 days). Any paper you kept 5 days ago disappears from `Kept` the moment you hit Refresh because `kept` is filtered against `items` (`items.filter { verdicts[it.id]?.contains("keep") == true }`)! Persist a minimal snapshot of kept/liked `Item` metadata in `saved_items.json` when an item is kept or liked so your reading list *never* silently vanishes on Refresh — and so your taste vectors retain liked papers from previous weeks.

---

## 5. Scholarly craft & quiet reading ergonomics

Small design refinements that compound every single day:

- **Typography controls inside the Reader (just two knobs).** A quiet `Aa` toggle in the reader top bar for text size (`Compact` / `Standard` / `Large`) and light/dark/sepia override (defaulting to system theme, with an optional "Always warm paper" or "Always reading room" override for late-night reading when the OS is still in light mode).
- **Save reader scroll position per article.** Academic papers on `arxiv.org/html/` are 30–60k characters long; persisting `scrollOffset` per `itemId` lets you read Sections 1–3 on the train and resume at Section 4 in the evening.
- **Section jump drawer (Table of Contents) for long articles.** Because `ArticleReader` already parses `BlockKind.HEADING` and `BlockKind.SUBHEADING` cleanly (`1 Introduction`, `2 Definitions`, `3 Experiments`, `5 Limitations`), exposing a quiet floating/top-bar `"Contents"` sheet with tap-to-scroll turns a 40-page arXiv HTML paper into something genuinely navigable on a phone screen.
- **Swipe-to-keep / subtle haptic tick on double-tap Like.** Keep animations whisper-quiet, but a single crisp `HapticFeedbackType.TextHandleMove` pulse when double-tapping to Like gives physical confirmation without needing a loud heart-explosion overlay.
- **Background daily fetch via WorkManager (optional).** Refreshing once per morning on Wi-Fi so the morning edition is already waiting offline when you open the app — while still never prefetching article bodies until you tap `Read here`.
