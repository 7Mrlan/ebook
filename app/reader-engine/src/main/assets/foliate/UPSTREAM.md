# Foliate vendoring and local patches

Upstream: https://github.com/johnfactotum/foliate-js
Pinned baseline: `78914aef4466eb960965702401634c2cb348e9b1` (MIT; retain LICENSE).
The eight core files below were byte-for-byte verified against that fixed upstream commit before remediation.

Application modules: `host.html`, `host.js`, `native-loader.js`, `paged-touch.js`, `navigation-queue.js`. Android owns ZIP handles and supplies session-specific ordinary-200 archive entries; no Range reader or whole-book JS ZIP fetch is used by the host.

Local patches to preserve during upstream updates:

- `epub.js`: href lookup Map; remove book executable nodes/event attributes; explicit cache clearing after renderer ownership release; destroy clears URL/ref/child indexes.
- `paginator.js`: unregister the CSS transform listener and observers on destruction; reject delayed/failed iframe loads; bind paged touch only while enabled, keep scroll compositor input unblocked, serialize renderer navigation and expose idle/visible-position boundaries; invalidate queued gestures across mode/axis/owner changes, suppress synthetic clicks before host tap handlers, guard page endpoints/active-drag anchors and compute exactly one page from the gesture origin.
- `progress.js`: prefix/binary section lookup; linear=no endpoints; distinguish section fraction, page-start total fraction and upstream page-end total fraction; zero-size guard.
- `fixed-layout.js`: same-spread direct navigation updates the selected side and reports its actual position.
- `view.js`, `epubcfi.js`, `overlayer.js`, `text-walker.js` remain unmodified at this checkpoint.

Upgrade checks must cover listener lifecycle, Blob load/unload ownership, canonical URI/CFI contracts, pre-layout style insertion, font completion, touch cancellation/click order/RTL projection and fixed-layout location reporting. Read `docs/performance/2026-10-26-foliate-remediation.md` in the repository for implementation evidence and outstanding device acceptance. Do not infer performance from these hashes.

SHA-256 of current core files at the remediation checkpoint:

- `view.js`: `e0093af921feb03bb58fb51aeedc321fa108a4158d215f6913ecf7925415c945`
- `paginator.js`: `136a558fd96ef9de5b39cd75105f9783677dfa60d9cce9fb30a163f2347cb429`
- `epub.js`: `1490ab41a5a1d0a9cf2cfdda22a78a4e1ced74eeef0f44a2d91c41bc437be9cc`
- `progress.js`: `571145891570b4e4a8a3876ef5ed22d8283a3cc3822a4c06833eea51fbc9655e`
- `epubcfi.js`: `e1a688ad5c84bf31f33cef467f92c7a6d060a0f17ec37c1d3c048e9c7b1cf645`
- `fixed-layout.js`: `2de8d7fbc2931e9390ea9cd93a47822b6ca1fea69c85daafdb1ca2f68128b6d3`
- `overlayer.js`: `d3d3396e3083277ccbd4f17c407621159b22a407107e43ce75ca3014578094fb`
- `text-walker.js`: `4ad740ab6142b5be428700ef4d270253cef6649cf6e047ae7d2698a7aec65e92`
