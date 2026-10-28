# Fullscreen Reader Search Implementation Plan

> Execution uses subagent-driven-development for the isolated search subsystem, followed by spec and quality review. Project instructions override generic test/commit defaults: work only on develop, do not rebuild the removed test infrastructure, do not start devices, preserve unrelated work.

**Goal:** Ship the approved jade/ink-blue fullscreen search UI and working scope/mode/case/diacritics controls for the actual reader.
**Architecture:** A shared chapter-streaming matcher supplies original UTF-16 spans and format-specific anchors. Compose owns cancellable query generations and display state. Engines retain ZIP/PDF/session ownership; no whole-book DOM or eager indexing.
**Tech stack:** Kotlin/Compose, Android ICU, RE2/J 1.8; current Foliate/native text/AndroidX PDF adapters.

## Frozen engine contract
Create `ReaderSearch.kt` in reader-engine:
- `enum class ReaderSearchMode { CONTAINS, WHOLE_WORD, REGEX, PROXIMITY }`
- `enum class ReaderSearchScope { BOOK, CHAPTER }`
- `data class ReaderSearchOptions(val scope: ReaderSearchScope = BOOK, val mode: ReaderSearchMode = CONTAINS, val matchCase: Boolean = false, val matchDiacritics: Boolean = false, val proximityDistance: Int = 20)`
- `data class ReaderSearchRequest(val query: String, val options: ReaderSearchOptions = ReaderSearchOptions(), val currentEntry: Int = 0, val limit: Int = 500)`
- `data class ReaderSearchSpan(val start: Int, val endExclusive: Int)`
- `data class ReaderSearchPage(val matches: List<ReaderSearchMatch>, val truncated: Boolean = false)`
- Extend `ReaderSearchMatch(text,anchor)` compatibly with `entryIndex:Int=0, entryTitle:String="", path:String="", sourceStart:Int=0, sourceEnd:Int=0, excerptStart:Int=0, matchedText:String="", spans:List<ReaderSearchSpan>=emptyList()`.
- Add overload `ReaderSession.search(request):ReaderSearchPage`, retain string/limit API for callers.
- Shared suspend runner `searchReaderEntries(metadata,request,readText:suspend(Int)->String,anchor:suspend(Int,Int,Int,String)->ReaderAnchor):ReaderSearchPage`; anchor receives entry/start/end/full original source. Include bounded results, cancellation, no silent partial results on corruption; expose a compiled matcher for regression probing without permanent old test infrastructure.

## Tasks
- [x] Search subsystem: Readium-compatible ICU StringSearch literals/whole words, RE2/J nonbacktracking regex, bounded positional proximity. Validate invalid syntax/limits, Unicode expansion/decomposition, cancellation, repeated matches and result cap.
- [x] Adapt Foliate/TXT/PDF and session lease. EPUB use quote/context with exact DOM range navigation instead of approximate fraction alone; PDF retain per-match boxes where API exposes them. Never swallow cancellation or close shared archives.
- [x] Implement reusable native fullscreen overlay, 14 duotone vector icons, jade/ink-blue surfaces without borders, bold teal chapter titles, loading draw animation, dropdown controls, collapse and error/empty/cancel states. Protect generation/source identity and preserve result scroll/query on return.
- [x] Route both EngineReaderScreen and native/edited ReaderScreen to it. Connect edit/replace through existing guarded draft mutation callback only when source excerpt can be verified; PDF has no text editing.
- [x] Review spec coverage, then independent code quality/ownership review and repairs.
- [x] Run from app: `./gradlew :app:compileDebugKotlin :app:lintVitalRelease :app:assembleRelease --console=plain`. No emulator. Record results and device limitations in docs/performance.

## Final source-backed algorithm decision (user correction, 2026-10-28)

The user explicitly revoked the outward/current-chapter-first proposal. Do not implement or revive it. Follow liseur's actual search: trim and explicitly submit, cancel previous work, sequential publication reading order starting at 0, publish each completed resource, append stable results, cap the UI at 500. Keep a way-back tag for the position before the last hit navigation. Search query/results/scroll remain available when returning to the result list.

liseur delegates ordinary matching to Readium StringSearchService. Android ICU StringSearch is used directly on original UTF-16 text for contains/whole-word, with locale collation and ICU boundaries. Case-sensitive ordinary matching also enables accent sensitivity, as Readium does. RE2/J adds nonbacktracking regex, with explicit unsupported syntax errors; proximity adds bounded terms and Unicode-codepoint gaps. No unqualified best-algorithm or device speed claims.

Sources inspected: https://github.com/chmouel/liseur/blob/main/app/src/main/kotlin/com/chmouel/liseur/reader/ReaderViewModel.kt ; https://github.com/chmouel/liseur/blob/main/app/src/main/kotlin/com/chmouel/liseur/reader/ReaderScreen.kt ; https://github.com/readium/kotlin-toolkit/blob/develop/readium/shared/src/main/java/org/readium/r2/shared/publication/services/search/StringSearchService.kt ; https://github.com/google/re2j .

## Editing boundary found during adversarial review

Modern publication search uses reading-order resources/Jsoup text, while existing native source writeback uses TOC sections and a different canonical text mapper. Modern EPUB/MOBI and PDF result cards therefore explicitly disable edit/replace with a reason; locating and all search dropdown options remain implemented. TXT and legacy native text edits retain the existing draft/transaction path, source identity guards, whole-excerpt expected-text validation and precise disjoint change plans. A modern publication round-trip mapper is a separate unfinished capability; do not claim that source editing is supported there.
