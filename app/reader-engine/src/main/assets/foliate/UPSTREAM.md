# Foliate vendoring and local patches

Upstream: https://github.com/johnfactotum/foliate-js
Pinned baseline: `78914aef4466eb960965702401634c2cb348e9b1` (MIT; retain LICENSE).
The eight core files below were byte-for-byte verified against that fixed upstream commit before remediation.

Application modules: `host.html`, `host.js`, `native-loader.js`, `paged-touch.js`, `navigation-queue.js`, `surface-utils.js`, `publication-background.js`, `reader-colors.js`, `continuous.js`, `page-deck.js`, `page-transition.js`. The host loads the selected non-CSS-connected FontFace in parallel with archive initialization and registers that same face in each live document before layout. The continuous window compensates structural insertions synchronously before paint, then refines on the next frame without absorbing user scroll deltas; failed/unready paged documents remain reachable for subsequent font replacement. Android owns ZIP handles and supplies session-specific ordinary-200 archive entries; no Range reader or whole-book JS ZIP fetch is used by the host.

Reader color ownership is captured with the publication background before injection. Explicit reader palettes replace ordinary text color/text-fill even in light mode; illustrated canvases, SVG/math and local filled surfaces retain authored pairs. Returning to publisher colors restores original inline values and priorities. This adds no text nodes or layout properties; the host applies the same color policy to newly loaded, retained and rolled-back documents.

Local patches to preserve during upstream updates:

- `epub.js`: href Map, book-script stripping, root URL lease tickets, parent dependency graph and single-flight producers; generation/URL guards, cycle cutoff and release-triggered bounded GC. Normal resource completion does not repeatedly scan the growing graph.
- `paginator.js`: capture illustrated publication canvases before reader CSS and paint their background once outside the text column; unregister the CSS transform listener and observers on destruction; reject delayed/failed iframe loads; bind paged touch only while enabled, keep scroll compositor input unblocked, serialize renderer navigation and expose idle/visible-position boundaries; invalidate queued gestures across mode/axis/owner changes, suppress synthetic clicks before host tap handlers, guard page endpoints/active-drag anchors and compute exactly one page from the gesture origin; surface-only child renderers own a URL-guarded section lease and release it on error/close.
- `progress.js`: prefix/binary section lookup; linear=no endpoints; distinguish section fraction, page-start total fraction and upstream page-end total fraction; zero-size guard.
- `fixed-layout.js`: same-spread direct navigation updates the selected side and reports its actual position; portrait single pages default to fit-width so the book page owns the whole width (landscape and spreads keep fit-page), overflow follows the page via auto margins instead of the Chrome 115+ `safe` keyword, viewport measured from clientWidth/clientHeight, and each new page resets the host scroll position.
- `view.js`: selects bounded continuous scroll or live page-deck renderer by flow, retains fixed layout; same-book flow changes keep a bounded hidden candidate until layout/CFI commit, restore the old live renderer on failure and fence retired position events. Retired load initialization uses its previous host font/conversion; links/language handlers install once per actual document while load/promotion notifications remain repeatable.
- `epubcfi.js`, `overlayer.js`, `text-walker.js` remain unmodified at this checkpoint.

Upgrade checks must cover listener lifecycle, Blob load/unload ownership, canonical URI/CFI contracts, pre-layout style insertion, font completion, touch cancellation/click order/RTL projection and fixed-layout location reporting. Read `docs/performance/2026-10-26-foliate-remediation.md` in the repository for implementation evidence and outstanding device acceptance. The continuous window and adjacency principles were researched against Readest fork `4735e67932578d4f3510276412a1a196d482d66b`; its large paginator/chunker was not copied wholesale. Do not infer performance from these hashes.

Recent-reader reuse retains at most one quiescent live rendition behind a fresh UI lease. Host park/resume must validate readiness and the exact persisted CFI on both boundaries; scrolling compensation, stale callbacks, configuration changes and memory pressure invalidate reuse. A cached metadata object alone is not a ready rendition.

Paged touch keeps its original 8px activation slop and uses origin-based reversal hysteresis: returning through neutral retracts the existing preview instead of exchanging page owners. A prepared animation surface synchronously paints the current gesture progress on construction; it must not reset to zero until a later RAF. Preserve click suppression, cancellation, axis/RTL mapping and accepted-turn ownership when updating these application modules.

SHA-256 of current core files at the remediation checkpoint:

- `view.js`: `1864fab6a9b0ef2aa7d817d94a8107219a98a0613fdd6287cbc510762628c227`
- `paginator.js`: `4d4e2a136d2553183def0dc9c52f2b92976fa4e610ebf5b709b197668510190b`
- `epub.js`: `eac71d2b87f5f5134d11f935833d9d8b9892b918e87926ca5b137370b9890a0c`
- `progress.js`: `571145891570b4e4a8a3876ef5ed22d8283a3cc3822a4c06833eea51fbc9655e`
- `epubcfi.js`: `e1a688ad5c84bf31f33cef467f92c7a6d060a0f17ec37c1d3c048e9c7b1cf645`
- `fixed-layout.js`: `adc70dcef6c5275c625ee4160749960ff83bcc7d6264eebbc6bc5d8224807530`
- `overlayer.js`: `d3d3396e3083277ccbd4f17c407621159b22a407107e43ce75ca3014578094fb`
- `text-walker.js`: `4ad740ab6142b5be428700ef4d270253cef6649cf6e047ae7d2698a7aec65e92`

Application layout helpers at the four-way reader-margin wiring checkpoint:

- `surface-utils.js`: `8fb1525cafeecc42af542ea959258e7af5a319469bbd0bf70a92e5109b4ba507`
