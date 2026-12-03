package com.eyue.reader.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.eyue.reader.data.*
import com.eyue.reader.engine.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import org.json.JSONObject
import java.util.UUID

private val editorLineBreak = Regex("\r\n|[\r\n]")

private fun editorText(text: String): String = editorLineBreak.replace(text, "\n")

private fun restoreEditorLineBreaks(original: String, edited: String): String {
    val separators = editorLineBreak.findAll(original).map { it.value }.toList()
    val normalized = editorText(edited)
    if (normalized.count { it == '\n' } != separators.size) return normalized
    val replacements = separators.iterator()
    return editorLineBreak.replace(normalized) { replacements.next() }
}

/** The field always contains original source text, never the reader's Chinese display conversion. */
@OptIn(kotlinx.coroutines.FlowPreview::class, ExperimentalLayoutApi::class)
@Composable
internal fun PublicationEditor(currentBook: Book, anchor: ReaderAnchor.Publication, match: ReaderSearchMatch? = null,
    onSave: suspend (String, ReaderTextPreview?) -> Unit, onDismiss: () -> Unit, initialReplacement: String? = null,
    paper: Color = MaterialTheme.colorScheme.surface, ink: Color = MaterialTheme.colorScheme.onSurface) {
    val book = remember(currentBook.id, anchor) { currentBook }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember(book.id) { ReaderEditDraftStore(context) }
    val href = remember(anchor) { JSONObject(anchor.locator).getString("href").substringBefore('#') }
    var original by remember { mutableStateOf<String?>(null) }
    var draftId by remember { mutableStateOf(UUID.randomUUID().toString()) }
    var value by remember { mutableStateOf(TextFieldValue()) }
    var from by remember { mutableIntStateOf(0) }
    var until by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var autosaveJob by remember { mutableStateOf<Job?>(null) }
    var autosaveRevision by remember { mutableIntStateOf(0) }
    var recoverable by remember { mutableStateOf<ReaderEditDraft?>(null) }
    val fieldFocus = remember { FocusRequester() }
    suspend fun persist() {
        if (recoverable != null) return
        val source = original ?: return
        val text = value.text; val start = from; val end = until; val id = draftId
        withContext(Dispatchers.IO) {
            val replacement = restoreEditorLineBreaks(source.substring(start, end), text)
            val target = source.substring(0, start) + replacement + source.substring(end)
            if (target == source) store.delete(book.id, id)
            else store.save(ReaderEditDraft(id, book.id, requireNotNull(book.sourceSha256), book.contentVersion.toLong(), href,
                source, target, JSONObject(anchor.encode()).put("editorRange", JSONObject().put("start", start).put("end", end)).toString(), System.currentTimeMillis()))
        }
    }
    fun save() { scope.launch {
        saving = true; error = null
        try {
            autosaveJob?.cancelAndJoin()
            persist()
            val source = requireNotNull(original)
            val start = from; val end = until
            val replacement = restoreEditorLineBreaks(source.substring(start, end), value.text)
            val preview = if (end - start in 1..1024 && replacement.length <= 2048) {
                withContext(Dispatchers.Default) {
                    val fingerprint = PublicationEditMigration.fingerprint(source)
                    val selected = source.substring(start, end)
                    ReaderTextPreview(href, selected, replacement, fingerprint.prefix[start],
                        fingerprint.length, fingerprint.hash, fingerprint.hash2,
                        mergeParagraphs = PublicationTextPatch.isParagraphMerge(selected, replacement))
                }
            } else null
            onSave(draftId, preview)
        }
        catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            error = failure.message ?: "保存失败，草稿已保留"
        } finally { saving = false }
    } }
    LaunchedEffect(book.id, book.contentVersion, href) {
        val editorOpenedAt = System.nanoTime()
        try {
            val resource = withContext(Dispatchers.IO) { EpubTextEditor.read(prepareReaderSource(context, book), href) }
            original = resource.text
            val quote = JSONObject(anchor.locator).optJSONObject("text")
            val selected = match?.text ?: quote?.optString("sourceHighlight", quote.optString("highlight")).orEmpty()
            val proposed = match?.excerptStart ?: quote?.optInt("sourceStart", -1) ?: -1
            val exactEnd = if (match == null) quote?.optInt("sourceSelectionEnd", -1) ?: -1 else -1
            if (selected.isNotEmpty() && proposed >= 0 && exactEnd in proposed + 1..resource.text.length) {
                from = proposed
                until = exactEnd
            } else {
                val start = if (selected.isEmpty()) 0 else if (proposed >= 0 && resource.text.startsWith(selected, proposed)) proposed
                    else resource.text.indexOf(selected).takeIf { it >= 0 && resource.text.indexOf(selected, it + 1) < 0 }
                        ?: error("选区无法唯一对应原文，请改用搜索编辑或章节编辑")
                from = start
                until = if (selected.isEmpty()) resource.text.length else start + selected.length
            }
            require(until - from <= 100_000) { "此章过长，请搜索或选择较短段落编辑" }
            val initialText = editorText(initialReplacement ?: resource.text.substring(from, until))
            value = TextFieldValue(initialText, if (selected.isNotEmpty()) TextRange(0, initialText.length) else TextRange(0))
            recoverable = withContext(Dispatchers.IO) { store.load(book.id).filter { it.resourceHref == href }.maxByOrNull { it.createdAt } }
            ready = true
            android.util.Log.i("EreadPerf", "editorReady ${(System.nanoTime() - editorOpenedAt) / 1_000_000}ms")
        } catch (failure: Exception) { if (failure is CancellationException) throw failure; error = failure.message }
    }
    LaunchedEffect(ready, from, until, recoverable, saving, autosaveRevision) {
        autosaveJob = currentCoroutineContext()[Job]
        if (ready && recoverable == null && !saving) snapshotFlow { value.text }.distinctUntilChanged().debounce(500).collect {
            try { persist() } catch (failure: Exception) { if (failure is CancellationException) throw failure; error = "草稿保存失败：${failure.message}" }
        }
    }
    fun closeKeepingDraft() { if (!saving) scope.launch {
        try { autosaveJob?.cancelAndJoin(); persist(); onDismiss() } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            error = "草稿保存失败：${failure.message}"
            autosaveRevision++
        }
    } }
    LaunchedEffect(ready, recoverable) {
        if (ready && recoverable == null) { withFrameNanos { }; fieldFocus.requestFocus() }
    }
    Dialog(onDismissRequest = ::closeKeepingDraft, properties = DialogProperties(usePlatformDefaultWidth = false,
        dismissOnBackPress = !saving, dismissOnClickOutside = false)) {
        Surface(Modifier.padding(horizontal = 20.dp).widthIn(max = 560.dp).fillMaxWidth(),
            color = paper, contentColor = ink, shape = RoundedCornerShape(24.dp), shadowElevation = 12.dp) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("编辑原文", style = MaterialTheme.typography.titleLarge)
                Text("应用后继续阅读。轻点正文打开菜单，再点“保存”写回原件。", style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = .65f))
                recoverable?.let { pending ->
                    Text("发现本资源的未完成草稿")
                    Row {
                        TextButton(onClick = {
                            if (pending.expectedText != original)
                                error = "这段原文已经变化，旧草稿已保留，请先核对"
                            else scope.launch { try {
                                val range = withContext(Dispatchers.Default) {
                                    val savedRange = JSONObject(pending.anchorJson).optJSONObject("editorRange")
                                    var start = savedRange?.optInt("start", -1) ?: -1
                                    var end = savedRange?.optInt("end", -1) ?: -1
                                    if (start !in 0..pending.expectedText.length || end !in start..pending.expectedText.length) {
                                        start = 0
                                        while (start < minOf(pending.expectedText.length, pending.replacementText.length) && pending.expectedText[start] == pending.replacementText[start]) start++
                                        end = pending.expectedText.length
                                        var nextEnd = pending.replacementText.length
                                        while (end > start && nextEnd > start && pending.expectedText[end - 1] == pending.replacementText[nextEnd - 1]) { end--; nextEnd-- }
                                    }
                                    val nextEnd = pending.replacementText.length - pending.expectedText.length + end
                                    require(nextEnd in start..pending.replacementText.length && nextEnd - start <= 100_000) { "草稿修改范围过大，请缩小后编辑" }
                                    require(pending.replacementText.startsWith(pending.expectedText.substring(0, start)) &&
                                        pending.replacementText.endsWith(pending.expectedText.substring(end))) { "草稿范围不一致，原稿保留" }
                                    Triple(start, end, pending.replacementText.substring(start, nextEnd))
                                }
                                draftId = pending.id; from = range.first; until = range.second
                                value = TextFieldValue(editorText(range.third)); recoverable = null
                            } catch (failure: Exception) {
                                if (failure is CancellationException) throw failure
                                error = failure.message ?: "草稿恢复失败，原稿保留"
                            } }
                        }) { Text("恢复草稿") }
                        TextButton(onClick = { scope.launch {
                            try { withContext(Dispatchers.IO) { store.delete(book.id, pending.id) }; recoverable = null }
                            catch (failure: Exception) { if (failure is CancellationException) throw failure; error = failure.message }
                        } }) { Text("丢弃此草稿") }
                    }
                }
                if (saving) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("正在应用修改…", style = MaterialTheme.typography.bodySmall) }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (ready) OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth().heightIn(min = 88.dp, max = 248.dp).focusRequester(fieldFocus),
                    enabled = !saving && recoverable == null, textStyle = TextStyle(color = ink, fontSize = 18.sp, lineHeight = 28.sp),
                    shape = RoundedCornerShape(14.dp), maxLines = 8)
                else if (error == null) CircularProgressIndicator()
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { original?.let { value = TextFieldValue(editorText(it.substring(from, until))) } }, enabled = ready && !saving && recoverable == null) { Text("还原") }
                    TextButton(onClick = ::closeKeepingDraft, enabled = !saving) { Text("返回") }
                    Button(onClick = ::save, enabled = ready && !saving && recoverable == null && original?.let { editorText(value.text) != editorText(it.substring(from, until)) } == true) { Text("应用修改") }
                }
            }
        }
    }
}
