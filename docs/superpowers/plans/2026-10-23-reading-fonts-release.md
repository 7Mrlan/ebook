# Reading fonts and signed Release implementation plan

**Goal:** Bundle three real offline Chinese fonts, use the screenshot's handwritten spacious typography as the new/reset default, and deliver a Release APK with the independent production signing identity explicitly selected by the user.

**Architecture:** One font catalogue maps stored names to packaged resources and fixed font revision IDs. Layout and rendering share the same FontFamily. Existing imported files retain precedence. Fonts preload on a background dispatcher before a selection commits, with cancellation/last-choice ownership; no async fallback pagination is cached. Existing persisted typography is preserved, new/reset defaults change together in ReaderSettings and ReaderAppearance.

**Defaults inferred from the reference:** WenKai Lite Medium; 22sp text; 3sp letter spacing; 2.15 line-height multiplier; 0.9em paragraph gap; 30dp left/right margins. Keep reader status gutters and vertical margins. These approximate the screenshot proportions, not a claim of knowing the source app's exact values.

- [x] Investigate shared layout/pagination, font controls, profile serialization, cache keys and release/signing history. User explicitly chose a new independent formal certificate rather than the legacy debug identity.
- [x] Obtain author/AOSP fonts and full licenses; verify bytes, font tables and glyph coverage. Assets: resource fonts reader_wenkai/reader_serif/reader_sans, source/notice metadata in assets/fonts.
- [x] Add meaningful regressions for old saved/imported font preference preservation, new/reset appearance consistency, packaged font resolution/cache identity and font-selection cancellation/last choice.
- [x] Add catalogue/shared defaults; wire resource families into measurement/rendering and font-version cache identity; retain imported fonts and system fallbacks. Wire real choices into compact/full font panels and show full font licenses.
- [x] Preload default in background and selected family before commit; never parse a new font on every frame or list item. Preserve latest non-font edits and profile owner, reject late requests after dismissal.
- [x] Add opt-in Release signing config from a private properties file outside Git, create a persistent private production keystore with strong random credentials and restrictive permissions. Never print passwords. Bump local application build to 1.9.9 / 38; do not publish or rewrite remote download manifests.
- [x] Run focused tests, full suite and Release build. Verify certificate, APK alignment/signature, debuggable=false and actual installation/rendering on a separate verification AVD, preserving the existing debug app/data. Capture default reading; additional device font-choice runs stopped at the user’s request (selection regressions already completed).
- [x] Independently adversarially review font/cache/persistence and release configuration; fix material findings with regression coverage, record that the final independent re-review was quota-blocked; deliver signed production APK + checksum and commit source/assets/docs without design/ or secrets.

Final evidence: [reading release record](../../performance/2026-10-23-reading-release.md). User requested no further broad tests after the already running validation completed. Packaging now defaults to assembleRelease only.
