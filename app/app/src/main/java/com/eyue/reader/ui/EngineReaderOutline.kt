package com.eyue.reader.ui

import com.eyue.reader.engine.ReaderAnchor
import com.eyue.reader.engine.ReaderEntry

/** A TOC row keeps its structural path so duplicate titles and locators remain distinct. */
internal data class EngineOutlineNode(
    val key: String,
    val parentKey: String?,
    val entry: ReaderEntry,
    val href: String?,
    val chapter: Int,
    val depth: Int,
    val hasChildren: Boolean,
)

/**
 * Flattens once for the contents panel and provides indexed lookups for rendering and progress.
 * Callers should build it off the UI thread and retain it for the metadata/session lifetime.
 */
internal class EngineReaderOutlineIndex private constructor(
    val nodes: List<EngineOutlineNode>,
    private val byHref: Map<String, IntArray>,
    private val parentByKey: Map<String, String?>,
    private val progressLabels: List<String?>,
) {
    fun deepestMatch(href: String?): Int {
        if (href == null) return -1
        return byHref[href]?.maxByOrNull { nodes[it].depth } ?: -1
    }

    fun ancestors(index: Int): Set<String> {
        if (index !in nodes.indices) return emptySet()
        val expanded = LinkedHashSet<String>()
        var parent = nodes[index].parentKey
        while (parent != null) {
            expanded += parent
            parent = parentByKey[parent]
        }
        return expanded
    }

    /** O(1) per slider update after the caller resolves progressEntry once. */
    fun labelAtReadingOrder(index: Int): String? = progressLabels.getOrNull(index)

    companion object {
        fun build(
            entries: List<ReaderEntry>,
            readingOrder: List<ReaderEntry>,
            chapterByHref: Map<String, Int> = emptyMap(),
            readingOrderIndex: ((ReaderAnchor) -> Int?)? = null,
            checkActive: (() -> Unit)? = null,
        ): EngineReaderOutlineIndex {
            val rows = ArrayList<EngineOutlineNode>()
            val tocIndexByReadingOrder = IntArray(readingOrder.size) { -1 }
            val readingOrderByAnchor = buildMap<ReaderAnchor, Int> {
                readingOrder.forEachIndexed { index, entry -> putIfAbsent(entry.anchor, index) }
            }
            val readingOrderByHref = buildMap<String, Int> {
                readingOrder.forEachIndexed { index, entry -> entry.anchor.publicationHref()?.let { putIfAbsent(it, index) } }
            }
            fun flatten(children: List<ReaderEntry>, parentPath: String?, parentKey: String?, depth: Int) {
                children.forEachIndexed { childIndex, entry ->
                    checkActive?.invoke()
                    val path = if (parentPath == null) childIndex.toString() else "$parentPath/$childIndex"
                    val key = "toc:$path"
                    val href = entry.anchor.publicationHref()
                    rows += EngineOutlineNode(key, parentKey, entry, href, href?.let(chapterByHref::get) ?: -1,
                        depth, entry.children.isNotEmpty())
                    val orderIndex = readingOrderIndex?.invoke(entry.anchor)
                        ?: readingOrderByAnchor[entry.anchor]
                        ?: href?.let(readingOrderByHref::get)
                    if (orderIndex != null && orderIndex in tocIndexByReadingOrder.indices &&
                        (tocIndexByReadingOrder[orderIndex] < 0 || rows[tocIndexByReadingOrder[orderIndex]].depth < depth)) {
                        tocIndexByReadingOrder[orderIndex] = rows.lastIndex
                    }
                    flatten(entry.children, path, key, depth + 1)
                }
            }
            flatten(entries, null, null, 0)
            val hrefIndex = buildMap<String, MutableList<Int>> {
                rows.forEachIndexed { index, node -> node.href?.let { getOrPut(it) { mutableListOf() }.add(index) } }
            }.mapValues { (_, indices) -> indices.toIntArray() }
            val rowByKey = rows.associateBy { it.key }
            val labels = tocIndexByReadingOrder.map { match ->
                if (match < 0) null else {
                    generateSequence(rows[match]) { node -> node.parentKey?.let(rowByKey::get) }
                        .toList().asReversed().map { it.entry.title.trim() }.filter(String::isNotEmpty).joinToString(" / ")
                        .takeIf(String::isNotEmpty)
                }
            }
            return EngineReaderOutlineIndex(rows, hrefIndex, rows.associate { it.key to it.parentKey }, labels)
        }
    }
}

/** Structural path comparison also works for nodes without hrefs and duplicate anchors. */
internal fun visibleEngineOutlineNodes(nodes: List<EngineOutlineNode>, expanded: Set<String>): List<EngineOutlineNode> =
    buildList {
        val parents = nodes.associate { it.key to it.parentKey }
        val nodeByKey = nodes.associateBy { it.key }
        nodes.forEach { node ->
            var parent = node.parentKey
            var visible = true
            while (parent != null) {
                val parentNode = nodeByKey[parent]
                if (parentNode == null || parent !in expanded) {
                    visible = false
                    break
                }
                parent = parents[parent]
            }
            if (visible) add(node)
        }
    }
