package com.eyue.reader.ui

import com.eyue.reader.data.ReaderSettings
import kotlinx.coroutines.*

internal class ReaderFontSelection(private val scope: CoroutineScope,
    private val prepare: suspend (ReaderSettings) -> Unit) {
    private var job: Job? = null
    private var generation = 0L
    fun invalidate() { generation++; job?.cancel(); job = null }

    fun select(name: String, path: String?, current: () -> ReaderSettings,
        apply: (ReaderSettings) -> Unit, onError: (Exception) -> Unit = {}) {
        val owner = ++generation
        job?.cancel()
        val initial = current()
        job = scope.launch {
            try {
                prepare(initial.copy(fontName = name, fontPath = path))
                currentCoroutineContext().ensureActive()
                val latest = current()
                // Font parsing can finish after another choice/profile or spacing edit.
                // Only this choice may commit; merge typography into the current profile.
                if (owner == generation && latest.activeAppearanceProfileId == initial.activeAppearanceProfileId) {
                    apply(latest.copy(fontName = name, fontPath = path))
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                if (owner == generation && current().activeAppearanceProfileId == initial.activeAppearanceProfileId) onError(error)
            }
        }
    }
}
