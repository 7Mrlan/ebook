# Native theme interaction fixes implementation plan

> **For agentic workers:** Execute in this session; use an independent reviewer after implementation. Preserve the current backup changes based on `81da02c` and do not edit `design/`.

**Goal:** Stop scrolled cover layers from painting over app chrome and make all skins use continuous, interruptible interaction motion.

**Architecture:** The main page gets an explicit clipped viewport below the mode header and above bottom navigation. Animation state moves only small graphics layers; pixel style comes from geometry rather than quantized time. Theme snapshots retain one bounded owner and serialize capture, but a new interaction settles the pending logical change and removes the obsolete snapshot immediately.

**Tech Stack:** Existing Kotlin / Compose / Material 3 / PixelCopy; no new runtime dependencies.

## Investigation evidence

- [x] Read `docs/performance/README.md`, current UI theme record, navigation/state tests, root Scaffold, ReadingHome/BookCover, settings, motion actor and ViewModel actions.
- [x] Reproduce on the existing API 36 emulator without clearing data: comic → novel → scroll; the cover visibly paints above its list bounds into the header (`before-scroll.png`).
- [x] Identify explicit stepped easing: mode selector 6 steps/240ms, navigation 6 steps/260ms, theme mask 12 steps/630ms. These enforce visible holds even without slow frames.
- [x] Identify snapshot responsiveness gap: a full-screen old frame remains until reveal completion even when the user begins another interaction. Navigation has no explicit finish hook.
- [x] Collect comparable emulator `gfxinfo` samples for the same mode/navigation sequence per skin before and after. Distinguish software-emulator diagnostic data from physical-device claims.

## 1. Regression before fixes

Files: `ui/EReadAppNavigationRobolectricTest.kt`, `ui/NativeThemeControlsRobolectricTest.kt`, `ui/AppThemeMotionRobolectricTest.kt`; small diagnostic tags on the two moving indicators.

- [x] Add a solid-color cover fixture; switch modes and scroll. Capture the actual Compose root and require no cover-colored pixels within header chrome. Cover remains visible below the boundary. Keep independent saved list anchors and hidden-page disposal tests.
- [x] Advance the Compose test clock in 16ms increments during mode/navigation animation and sample the indicator bounds. Require more than 10 distinct positions across the transition, exposing the old 6-step holds. Include reduced-motion snap and rapid target reversal.
- [x] Block injected capture with a coroutine gate, then begin a new touch. Assert the latest requested theme applies once immediately, pending visual work ends, and the late callback never reapplies it. Also cover interruption after a non-null frame has been presented.
- [x] Run focused tests and record expected old failures before changing production behavior.

## 2. Viewport ownership

File: `ui/EReadApp.kt`.

- [x] Put `Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().testTag("main_page_viewport"))` after ModeTabs; place loading and selected destination inside it. Retain SaveableStateProvider keys and cover-cache owner. Clip the Scaffold content boundary as well so child layers cannot cross bottom navigation.
- [x] A page change settles any theme frame before committing tab/mode, including non-touch semantic/keyboard activation. Do not retain an outgoing destination or trigger any document/backup work.

## 3. Continuous controls and reveal

Files: `ui/LibraryModeSwitch.kt`, `ui/AppNavigationBar.kt`, `ui/AppThemeMotion.kt`.

- [x] Replace quantized pixel easing with continuous `FastOutSlowInEasing`; retain pixel geometry/colors. Translate the indicator with `graphicsLayer { translationX = animatedPosition.toPx() }`, avoiding placement per tick. Honor RTL with a direction multiplier or physical-slot target; all 3 skins use the same touch/selection semantics.
- [x] Replace the quantized tile-count union with a bounded set of staggered pixel rows whose leading edges advance continuously. Reuse one Path, precompute row delays based on click origin, clip/draw the old image once per frame. Every row reaches exact fully hidden/revealed endpoints; no per-frame sorting, bitmap allocation or composition reads.

## 4. Snapshot interruption

File: `ui/AppThemeMotion.kt`.

- [x] Keep `pendingApply: (() -> Unit)?` as the owner of an unapplied choice. Consume and clear it exactly once on capture completion or `finishForInteraction()`; generation/cancellation rejects late captures. `cancel()` intentionally discards it for disposal. A new pointer down calls finish before recording the new origin; ordinary taps do not allocate/capture anything.
- [x] Preserve capture mutex/NonCancellable callback ownership, bounded snapshot dimensions, render-thread bitmap lifetime and reduced-motion/eInk fallback. No data-format or cache invalidation changes.

## 5. Verification and adversarial review

- [x] Focused test command: from `app/`, run `./gradlew :app:testDebugUnitTest --tests '*EReadAppNavigationRobolectricTest' --tests '*NativeThemeControlsRobolectricTest' --tests '*AppThemeMotionRobolectricTest' --console=plain` with JBR 21 / SDK 35.
- [x] Run the full `:app:testDebugUnitTest :app:assembleDebug`, install without clearing data, replay comic/novel + scrolling and navigation for all skins. Existing full regressions cover cloud/batch entries and day/night/eInk policy; new tests cover interruption, reduced motion, RTL and rapid reversal. Capture before/after screenshots and raw emulator metrics; do not claim physical-device FPS from them.
- [x] Request independent adversarial review of the diff against `81da02c`: require reproducible file/line evidence for clipping, RTL, animation hot paths, snapshot cancellation, disposal, repeated/rapid selection and no hidden-page effects. Resolve material findings and rerun corresponding tests.
- [x] Record evidence/limits in `docs/performance/`, update its ledger, deliver a new debug APK and local commit; exclude `design/`.

## Completion

Implemented and independently adversarially reviewed; identified semantic-navigation and reduced-motion capture gaps were fixed and re-reviewed. Final integrated run: 135 suites, 1004 tests, 1001 passed / 3 optional MOBI cases skipped / 0 failures or errors. Clip negative control removed only the inner viewport clip and failed with 8610 header pixels; restored source passed. See [verification](../../performance/2026-10-23-ui-interactions.md).
