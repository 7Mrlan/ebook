package com.eyue.reader.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.*
import com.eyue.reader.data.Annotation
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val KindCoral = Color(0xFFFF8B7B)
private val KindViolet = Color(0xFFA78BFA)
private val KindAmber = Color(0xFFFFC24B)
private val KindMint = Color(0xFF5FD0A0)

private fun annotationTint(kind: AnnotationKind) = when (kind) {
    AnnotationKind.BOOKMARK -> KindCoral
    AnnotationKind.NOTE -> KindViolet
    AnnotationKind.HIGHLIGHT -> KindAmber
    AnnotationKind.UNDERLINE -> KindMint
}

private fun annotationGlyph(kind: AnnotationKind) = when (kind) {
    AnnotationKind.BOOKMARK -> KubaiIcon.BOOKMARK
    AnnotationKind.NOTE -> KubaiIcon.STICKY_NOTE
    AnnotationKind.HIGHLIGHT -> KubaiIcon.PAINTBRUSH
    AnnotationKind.UNDERLINE -> KubaiIcon.UNDERLINE
}

/**
 * 书签与笔记：底部升起面板。左滑单条露出删除，长按进入多选。
 * 搜索、类型筛选与删除回调保持原样，没有新增数据或命名。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun NotebookDialog(state: LibraryState, onDismiss: () -> Unit, onDelete: (String) -> Unit, onOpen: (Annotation) -> Unit) {
    var query by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf<AnnotationKind?>(null) }
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    val visible = state.annotations.filter { annotation ->
        val title = state.books.find { it.id == annotation.bookId }?.title.orEmpty()
        (kind == null || kind == annotation.kind) &&
            (query.isBlank() || annotation.quote.contains(query, true) || annotation.note.contains(query, true) || title.contains(query, true))
    }.sortedByDescending { it.createdAt }
    fun toggle(id: String) { selected = if (id in selected) selected - id else selected + id }
    fun exitSelection() { selecting = false; selected = emptySet() }
    // 减弱动效 / 墨水屏下退化 snap，规格只在门控为真时生效（同书架与外观配置列表）。
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.background,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag("notebook_dialog")) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (selecting) "已选 ${selected.size} 条" else "书签与笔记",
                    fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(if (selecting) "取消" else "关闭", fontSize = 13.sp, color = Olive,
                    modifier = Modifier.clip(appShape(8.dp)).clickable { if (selecting) exitSelection() else onDismiss() }
                        .padding(horizontal = 10.dp, vertical = 8.dp).testTag("notebook_close"))
            }
            if (!selecting) {
                Text("共 ${state.annotations.size} 条标注", color = Muted, fontSize = 11.sp,
                    modifier = Modifier.padding(top = 2.dp, bottom = 12.dp))
                OutlinedTextField(query, { query = it }, singleLine = true,
                    placeholder = { Text("查找书名、摘录或笔记", fontSize = 12.sp) },
                    leadingIcon = { KubaiGlyphIcon(KubaiIcon.SEARCH, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.fillMaxWidth())
                AnnotationFilterRow(kind, { kind = it }, Modifier.padding(vertical = 4.dp), tagPrefix = "notebook_annotation_filter")
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 470.dp).testTag("notebook_annotation_list"),
                verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                if (visible.isEmpty()) item {
                    Text(if (state.annotations.isEmpty()) "把喜欢的句子留下。\n阅读时可以添加书签、笔记或标记。" else "没有匹配的标注",
                        color = Muted, fontSize = 13.sp, lineHeight = 22.sp, modifier = Modifier.padding(vertical = 24.dp))
                }
                items(visible, key = { it.id }) { annotation ->
                    val book = state.books.find { it.id == annotation.bookId }
                    val picked = annotation.id in selected
                    SwipeableAnnotationRow(
                        // 侧滑删除、「删除所选」后该行淡出，下方条目从旧位置滑上新位置。
                        modifier = Modifier.animateItem(
                            fadeInSpec = if (motion) MotionTokens.itemFade else snap(),
                            fadeOutSpec = if (motion) MotionTokens.itemFade else snap(),
                            placementSpec = if (motion) MotionTokens.reflow else snap()),
                        annotation = annotation, bookTitle = book?.title.orEmpty(),
                        chapterTitle = book?.chapters?.getOrNull(annotation.chapterIndex)?.title.orEmpty(),
                        pageHint = if (annotation.imagePath != null) " · 正文插图"
                            else if (book?.format in setOf(BookFormat.PDF, BookFormat.IMAGES)) " · 第 ${annotation.pageIndex + 1} 页" else "",
                        selecting = selecting, picked = picked,
                        onClick = { if (selecting) toggle(annotation.id) else onOpen(annotation) },
                        onLongClick = { selecting = true; toggle(annotation.id) },
                        onDelete = {
                            onDelete(annotation.id)
                            if (picked) selected = selected - annotation.id
                        })
                }
            }
            if (selecting) {
                HorizontalDivider(color = Line, modifier = Modifier.padding(vertical = 8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.weight(1f))
                    Text("删除所选", fontSize = 14.sp, color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.clip(appShape(10.dp)).background(Color(0xFFFDECEA))
                            .clickable(interactionSource = rememberPressInteraction(), indication = null,
                        enabled = selected.isNotEmpty()) {
                                selected.forEach(onDelete); exitSelection()
                            }.padding(horizontal = 18.dp, vertical = 10.dp).testTag("notebook_delete_selected"))
                }
            }
        }
    }
}

/** 单条标注：左滑露出删除块，长按进入多选。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable private fun SwipeableAnnotationRow(modifier: Modifier = Modifier, annotation: Annotation, bookTitle: String, chapterTitle: String, pageHint: String,
    selecting: Boolean, picked: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, onDelete: () -> Unit) {
    val reach = 76.dp
    var drag by remember(annotation.id) { mutableFloatStateOf(0f) }
    val offset by animateFloatAsState(drag, label = "annotation-swipe")
    Box(modifier.fillMaxWidth()) {
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
            Row(Modifier.width(reach).fillMaxHeight().padding(vertical = 4.dp)
                .clip(appShape(12.dp)).background(KindCoral).clickable(interactionSource = rememberPressInteraction(), indication = null, onClick = onDelete)
                .testTag("annotation_delete_${annotation.id}"),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                KubaiGlyphIcon(KubaiIcon.TRASH, Color.White, Modifier.size(18.dp))
                Text("删除", fontSize = 11.sp, color = Color.White, modifier = Modifier.padding(top = 2.dp))
            }
        }
        Row(Modifier.fillMaxWidth().offset { IntOffset(offset.roundToInt(), 0) }
            .pointerInput(annotation.id, selecting) {
                if (selecting) return@pointerInput
                detectHorizontalDragGestures(
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        drag = (drag + amount).coerceIn(-reach.toPx(), 0f)
                    },
                    onDragEnd = { drag = if (drag < -reach.toPx() / 2) -reach.toPx() else 0f },
                    onDragCancel = { drag = 0f })
            }
            .clip(appShape(12.dp))
            .background(if (picked) MaterialTheme.colorScheme.primaryContainer
                else if (offset < -1f) MaterialTheme.colorScheme.background else Color.Transparent)
            .combinedClickable(interactionSource = rememberPressInteraction(), indication = null,
                onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 10.dp, horizontal = 8.dp),
            verticalAlignment = Alignment.Top) {
            if (selecting) {
                Box(Modifier.padding(end = 10.dp, top = 2.dp).size(20.dp)
                    .background(if (picked) Olive else MaterialTheme.colorScheme.surface, CircleShape)
                    .border(1.dp, if (picked) Olive else Line, CircleShape), contentAlignment = Alignment.Center) {
                    if (picked) KubaiGlyphIcon(KubaiIcon.CHECK, MaterialTheme.colorScheme.onPrimary, Modifier.size(13.dp))
                }
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    KubaiGlyphIcon(annotationGlyph(annotation.kind), annotationTint(annotation.kind), Modifier.size(17.dp))
                    Text(bookTitle, fontSize = 12.sp, color = Muted,
                        modifier = Modifier.weight(1f).padding(start = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (annotation.kind == AnnotationKind.HIGHLIGHT) {
                        Box(Modifier.size(12.dp).background(annotation.color?.let { Color(it.toInt()) } ?: Olive, CircleShape)
                            .border(1.dp, Line, CircleShape))
                    }
                }
                Text(annotation.quote, fontSize = 13.5.sp, lineHeight = 22.sp, maxLines = 3,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                if (annotation.note.isNotBlank()) Text(annotation.note, fontSize = 12.sp, color = Olive, modifier = Modifier.padding(top = 6.dp))
                Text("$chapterTitle$pageHint · ${SimpleDateFormat("MM.dd", Locale.CHINA).format(Date(annotation.createdAt))}",
                    color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
