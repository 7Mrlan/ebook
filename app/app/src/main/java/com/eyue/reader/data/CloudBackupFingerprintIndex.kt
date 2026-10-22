package com.eyue.reader.data

import android.os.SystemClock

internal class CloudBackupFingerprintIndex(
    repository: LibraryRepository,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val ttlMillis: Long = 30_000,
    private val compute: (LibraryState, Book, () -> Unit) -> String = { state, book, check ->
        check()
        cloudBackupFingerprint(repository, state, book).also { check() }
    }
) {
    internal data class Entry(
        val rawBook: Book,
        val book: Book,
        val annotations: List<Annotation>,
        val settings: ReaderSettings,
        val group: ShelfGroup?,
        val fingerprint: String,
        val checkedAt: Long,
        val forceEpoch: Long
    )

    internal data class Snapshot(
        val entries: Map<String, Entry> = emptyMap(),
        val annotationsSource: List<Annotation>? = null,
        val annotationsByBook: Map<String, List<Annotation>> = emptyMap(),
        val groupsSource: List<ShelfGroup>? = null,
        val groupsById: Map<String, ShelfGroup> = emptyMap()
    )

    internal class Candidate internal constructor(
        internal val owner: CloudBackupFingerprintIndex,
        internal val base: Snapshot,
        internal val next: Snapshot,
        val fingerprints: Map<String, String>
    )

    // IO scans own only their candidate. Publication on the ViewModel thread commits the
    // whole snapshot after checking its state/account/epoch; discarded work cannot renew TTLs.
    @Volatile private var committed = Snapshot()

    fun scan(state: LibraryState, forceEpoch: Long = 0, check: () -> Unit = {}): Candidate {
        val base = committed
        val now = clock()
        check()
        val annotations = if (state.annotations === base.annotationsSource) base.annotationsByBook else {
            val grouped = linkedMapOf<String, MutableList<Annotation>>()
            state.annotations.forEach { annotation ->
                check()
                grouped.getOrPut(annotation.bookId) { mutableListOf() }.add(annotation)
            }
            grouped.mapValues { (_, notes) -> check(); notes.sortedBy { it.id } }
        }
        val groups = if (state.groups === base.groupsSource) base.groupsById else buildMap {
            state.groups.forEach { group ->
                check()
                // The fresh algorithm uses find, so duplicate IDs must keep the first group.
                if (!containsKey(group.id)) put(group.id, group)
            }
        }
        val entries = linkedMapOf<String, Entry>()
        val fingerprints = linkedMapOf<String, String>()
        state.books.forEach { book ->
            check()
            if (!book.cloudEnabled || book.cloudOnly) return@forEach
            val old = base.entries[book.id]
            val normalized = if (old != null && old.rawBook === book) old.book else
                book.copy(cloudBackupAt = 0, cloudEnabled = true, cloudOnly = false, lastReadAt = 0)
            val notes = annotations[book.id].orEmpty()
            val settings = if (book.mode == LibraryMode.COMIC) state.comicSettings else state.settings
            val group = groups[book.groupId]
            // External size/mtime changes have no LibraryState revision. Expire on the next
            // observed scan after TTL, or immediately when the foreground/account epoch changes.
            val entry = if (old != null && old.forceEpoch == forceEpoch && now >= old.checkedAt &&
                now - old.checkedAt < ttlMillis && old.book == normalized && old.annotations == notes &&
                old.settings == settings && old.group == group) {
                if (old.rawBook === book) old else old.copy(rawBook = book)
            } else {
                // Only these notes/group participate in records-v2. The equivalent view avoids
                // repeating a whole-library filter/find inside every fresh computation.
                val view = state.copy(annotations = notes, groups = listOfNotNull(group))
                val fingerprint = compute(view, book, check)
                check()
                Entry(book, normalized, notes, settings, group, fingerprint, now, forceEpoch)
            }
            entries[book.id] = entry
            fingerprints[book.id] = entry.fingerprint
        }
        check()
        return Candidate(this, base, Snapshot(entries, state.annotations, annotations, state.groups, groups), fingerprints)
    }

    @Synchronized fun commit(candidate: Candidate): Boolean {
        if (candidate.owner !== this || candidate.base !== committed) return false
        committed = candidate.next
        return true
    }
}
