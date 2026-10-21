# Native app themes implementation plan

> **For agentic workers:** Use subagent-driven-development for the bounded independent components; the primary agent owns integration, review, build and device verification. Execute continuously under the user's explicit implementation request.

**Goal:** Implement the approved Editorial / Toon / Pixel themes, spruce-green default palette, themed controls and motion in the Android app without dropping existing reading, library or cloud functions.

**Architecture:** Persist a single device UI skin independently from per-mode reader appearance and day/night mode. Provide skin, motion policy, palette, shapes and typography through the root Compose theme. Theme switching captures at most one bounded old frame on request, reveals the live new theme in a draw-only overlay, and never keeps a second screen composition alive. Shared native controls use existing callbacks and state owners.

**Tech Stack:** Kotlin, existing Jetpack Compose / Material 3, Android PixelCopy (API 26+), Compose Canvas / Animatable. No new runtime library.

## Constraints and contracts

- Keep all work on `codex/native-themes`, based on performance fix `0661e04`. `design/` remains a reference artifact and is not rewritten by the Android implementation.
- Preserve SaveableStateProvider navigation ownership, bounded reader payloads, independent AtomicFile progress persistence, cloud generation/cancellation and lock semantics.
- Do not restore the removed support/donation entry.
- Keep source covers unchanged. Per-book reader appearance is separate from the app skin; do not overwrite user fonts, page backgrounds or appearance profiles.
- Existing semantic test tags remain valid. New UI choices use `settings_skin_editorial`, `settings_skin_toon`, `settings_skin_pixel`.
- Contract: `enum class AppSkin { EDITORIAL, TOON, PIXEL }`; `LibraryState.appSkin: AppSkin = AppSkin.EDITORIAL`; `ReaderViewModel.setAppSkin(skin: AppSkin)`.
- UI contract: `LocalAppSkin`, `LocalAppMotionEnabled`; `appColors(skin: AppSkin, dark: Boolean, eink: Boolean): ColorScheme`; theme root sets MaterialTheme typography / shapes, then provides the two locals.
- Controls contract: `LibraryModeSwitch(mode, onMode, modifier)`; `AppNavigationBar(selected, onSelect)`; `appIcon(AppIcon): ImageVector`.
- Progress contract: `BookProgressTrack(progress: Float, modifier: Modifier)`; `ReaderProgressSlider(value, onValueChange, onValueChangeFinished, modifier, valueRange = 0f..1f, steps = 0, enabled = true)`.

## Tasks

- [x] Baseline: run existing unit suite with Android Studio JBR 21 and local Android SDK; record suite counts and failures before implementation. Prepare emulator without clearing user data.
- [x] Persistence: add AppSkin, read/write `appSkin` with EDITORIAL fallback for missing/unknown values, expose ViewModel action. Add regression tests for old catalogues, each skin round trip, night/system resolution retaining skin, and positions surviving a skin-only save. Scope: data/AppSkin.kt, data/Models.kt, data/LibraryRepository.kt, ReaderViewModel.kt and new data tests.
- [x] Icons / segmented navigation: implement stable cached vectors for the approved core symbols and skin variants. Use shared sliding indicator in the library mode control, selected semantics and fixed icon/label alignment. Only the selected app page remains composed. Scope: ui/AppIcons.kt, ui/LibraryModeSwitch.kt, ui/AppNavigationBar.kt; tests of selection callback and semantic state where behavior is new.
- [x] Progress: implement Canvas track with detents, themed thumb and transient floating percentage using existing slider semantics; seek only on `onValueChangeFinished`, never calculate book layout during drag. Read-only book tracks stay read-only. Scope: ui/ThemedProgress.kt and meaningful interaction tests.
- [x] Theme foundation / motion: implement six color schemes and bounded shapes/type scales; e-ink overrides all skin colors. Observe animator duration scale and disable decorative motion for e-ink / reduced motion. Capture old frame only on explicit appearance changes; cancel stale requests, release temporary references after completion, static fallback on capture failure. Pixel mask tile order computed once, path reused; animated progress read in draw phase. Scope: ui/AppTheme.kt, ui/AppThemeMotion.kt, ui/AppMotionPolicy.kt and policy/transition tests.
- [x] Integrate: wire root theme and actions in EReadApp, add native theme previews in SettingsPreferences, replace mode switch/navigation, refresh ReadingHome and shelf styling using existing book/cloud callbacks, replace only the reader progress slider and bookmark affordance in ReaderScreen. Keep all pages, import/conflict and backup actions.
- [x] Review and verification: review diff for lifecycle and hot-path changes; run `:app:testDebugUnitTest :app:assembleDebug` once integrated; fix actual failures, then rerun affected checks and final full suite. Install APK on emulator, verify theme persistence, all skin/day-night choices, rapid toggles/navigation, novel/comic modes, reading slider, cloud/batch actions and e-ink. Capture actual screenshots and `dumpsys gfxinfo` evidence; distinguish emulator evidence from physical-device performance.
- [x] Record results in docs/performance and update this checklist. Deliver APK path and concrete verification limits; no FPS or memory promises without measurements.

## Verification commands

From `app/`:

```sh
env JAVA_HOME='/Applications/Android Studio.app/Contents/jbr/Contents/Home' ANDROID_HOME='/Users/lanwenxing/Library/Android/sdk' ./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain
```

Device commands use `/Users/lanwenxing/Library/Android/sdk/platform-tools/adb`. Preserve the app's existing data; do not use `pm clear` or emulator `-wipe-data`.

## Completion evidence

- Local implementation completed by the primary agent; attempted independent workers were unavailable because of quota. No independent code review is claimed.
- Final integrated run: 131 suites / 952 tests, 949 passed / 3 optional MOBI corpus tests skipped / 0 failures or errors. Debug APK built and installed.
- Baseline command succeeded using existing up-to-date results; the final integrated suite executed after the changes. Historical baseline counts were not treated as a fresh measurement.
- Native emulator interaction, screenshots, transition recording and remaining physical-device limits: [verification record](../../performance/2026-10-21-native-themes.md).
