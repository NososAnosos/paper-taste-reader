# Paper Taste Reader

An Android reader for [paper-taste](https://github.com/likelytobelaura/paper-taste),
Laura Bocek's daily quality-ranked feed of new AI research: arXiv papers, lab
blogs, and essays, scored by a transparent heuristic and ranked quality × recency.

The feed is a fine dataset and a fine digest. This app is the missing chair by
the window: the day's items as a swipeable deck of cards you can actually read
and sort on a phone.

<img src="docs/screenshot-deck-dark.png" width="300" alt="The deck in dark mode: a paper with a +15 taste boost from the reader's likes">

## Screenshots

<img src="docs/screenshot-deck-light.png" width="270" alt="The deck in light mode"> <img src="docs/screenshot-blog-dark.png" width="270" alt="A blog essay card with its why-it-ranked-here footnotes"> <img src="docs/screenshot-taste-light.png" width="270" alt="A paper with a +3 taste boost"> <img src="docs/screenshot-caught-up.png" width="270" alt="The caught-up state when the edition is read">

## What it does

- **Deck.** Cards ranked the way the digest ranks them (quality × recency,
  10-day half-life). Swipe through; each card shows source, date, kind, the
  quality score, and the feed's own "why it ranked here" reasons as footnotes.
- **Verdicts.** Double-tap to Like. Buttons mark Read (removes from the deck)
  or Keep (files it in your reading list). All stored on-device as JSON.
- **A small taste learner.** Papers similar to ones you liked gain a boost
  (term-vector similarity over title + summary, capped at +15), applied when
  you tap "Re-rank with my likes." The card tells you when a boost is yours.
- **Read here.** Many items can be read in-app: arXiv papers via their native
  HTML versions, blog posts via a small readability-style extractor. Fetching
  happens only when you tap, text is cached on-device, and the canonical link
  and attribution stay visible. Anything else falls back to the browser.
- **Kept that keeps.** Kept and liked papers are snapshotted on-device, so
  your reading list survives the feed's 3-day refresh window.
- **Search and sharing.** Keyword search across the loaded feed; share your
  kept + liked picks as a linked list, or share a single article from Kept.
- **Light and dark.** "Archival paper" by day, "quiet reading room" by night,
  following the system setting. Serif throughout (Spectral, OFL).

## Install

Grab the APK from [Releases](../../releases) and install it. Plainly: the
release APK is **debug-signed**; it is a personal project build, not a store
build. Android will ask you to allow installs from your browser or files app.

Or build it yourself:

```
# needs an Android SDK and JDK 17+
gradle assembleDebug   # or open in Android Studio
```

The app ships with a bundled snapshot of the feed for first run, then
refreshes from the newest daily files in the paper-taste repo.

## How it works

- Data: `data/items/*.jsonl` from the paper-taste repo (fetched via the
  GitHub contents API, cached on-device). The bundled snapshot is the same
  data, frozen at build time.
- Ranking math is the feed's own; the taste boost is local and explainable,
  shown on the card, never hidden.
- The in-app reader fetches from the item's own URL at tap time. Nothing is
  prefetched, nothing is re-hosted.
- No accounts, no analytics, no network calls except the feed refresh and
  the articles you choose to open.

## Notes on the build

- [BUILD-NOTES.md](BUILD-NOTES.md): what the design pass changed, the
  per-source reading investigation, and where it compromised.
- [SUGGESTIONS.md](SUGGESTIONS.md): a ranked roadmap written by the design
  agent (a two-sided taste model, exposing the 7-axis signal breakdown,
  margin notes, and more).

## Credit

The feed, the scoring, and the taste rubric are Laura Bocek's work:
[likelytobelaura/paper-taste](https://github.com/likelytobelaura/paper-taste).
This reader is an independent companion built by Kristopher Richards with his
agent fleet (design pass by Neon, a Gemini 4 model) on Christmas Eve 2026,
because the feed deserved a reading chair.

MIT licensed; the feed data belongs to its project and its sources.
