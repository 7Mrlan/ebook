package com.eyue.reader.ui

import android.graphics.Bitmap
import android.util.LruCache
import android.view.View
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable fun ReadingHome(books: List<Book>, readingSeconds: Long, onOpen: (Book) -> Unit, onShelf: () -> Unit, onImport: () -> Unit,
    onCloud: ((Book) -> Unit)? = null, cloudBusy: Boolean = false, cloudBookId: String? = null,
    cloudTaskLabel: String = "", cloudFraction: Float? = null, onCancelCloud: ((Book) -> Unit)? = null,
    cloudCanCancel: Boolean = false, cloudTransfers: Map<String, CloudTransferProgress> = emptyMap(),
    cloudDirtyBookIds: Set<String> = emptySet()) {
    fun transfer(book: Book) = cloudTransfers[book.id] ?: if (cloudBookId == book.id)
        CloudTransferProgress(cloudTaskLabel, cloudFraction, cloudCanCancel) else null
    val history = books.filter { it.lastReadAt > 0 }.sortedByDescending { it.lastReadAt }
    val featured = history.firstOrNull() ?: books.firstOrNull()
    LazyColumn(Modifier.fillMaxSize().testTag("reading_home"), contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item { if (featured != null) FeaturedBook(featured, history.isNotEmpty(), { onOpen(featured) },
            onCloud?.let { { it(featured) } }, cloudBusy || transfer(featured) != null, transfer(featured) != null,
            transfer(featured)?.stage.orEmpty(), transfer(featured)?.fraction,
            onCancelCloud?.let { { it(featured) } }, transfer(featured)?.cancellable == true, featured.id in cloudDirtyBookIds) else EmptyLibrary(onImport) }
        item {
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                StatCell("${readingSeconds / 60}", "累计分钟", Modifier.weight(1f))
                Box(Modifier.width(1.dp).height(28.dp).background(Line))
                StatCell("${books.size}", "书架藏书", Modifier.weight(1f))
                Box(Modifier.width(1.dp).height(28.dp).background(Line))
                StatCell("${books.count { it.progress >= .999f }}", "已读完", Modifier.weight(1f))
            }
        }
    }
}

@Composable private fun FeaturedBook(book: Book, resume: Boolean, onOpen: () -> Unit, onCloud: (() -> Unit)?,
    cloudBusy: Boolean, cloudInProgress: Boolean, cloudTaskLabel: String, cloudFraction: Float?,
    onCancelCloud: (() -> Unit)?, cloudCanCancel: Boolean, cloudDirty: Boolean) {
    val interaction = remember(book.id) { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // 门控与书架同一份判断（减弱动效 / 墨水屏），压按弹簧走全局令牌，不再各自手写一份。
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    val scale by animateFloatAsState(if (pressed) .98f else 1f,
        reducedOr(motionSpring, motion), label = "featured-cover")
    val pct = (book.progress.coerceIn(0f, 1f) * 100).toInt()
    // 首书卡片用普通玻璃面，不再整块铺浅主色：纸面上一块浅蓝会把玻璃的
    // 上缘光与投影盖掉，身份色改由标题、进度与主按钮承担。
    Column(Modifier.fillMaxWidth().liquidGlass(20.dp).padding(16.dp)) {
        Row(Modifier.fillMaxWidth()) {
            BookCover(book, Modifier.width(72.dp).height(108.dp).graphicsLayer { scaleX = scale; scaleY = scale }
                .clickable(interactionSource = interaction, indication = null, enabled = !book.cloudOnly) { onOpen() },
                onCloud, cloudBusy, cloudInProgress, cloudTaskLabel, cloudFraction,
                onCancelCloud, cloudCanCancel, cloudDirty)
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                Text(if (book.cloudOnly) "云端待下载" else if (resume) "上次读到这里" else "从这里开始",
                    fontSize = 12.sp, color = Muted, maxLines = 1)
                Text(book.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                if (book.author.isNotBlank()) Text(book.author, color = Muted, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    BookProgressTrack(book.progress, Modifier.weight(1f))
                    Text("$pct%", fontSize = 12.sp, color = Olive, modifier = Modifier.padding(start = 8.dp))
                }
                Text(if (resume) chapterLabel(book) else "${book.format.name} · ${book.chapters.size} 章",
                    fontSize = 12.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp))
                Button(onClick = { if (book.cloudOnly) onCloud?.invoke() else onOpen() },
                    enabled = !book.cloudOnly || onCloud != null && !cloudBusy,
                    modifier = Modifier.padding(top = 10.dp).height(38.dp).widthIn(min = 100.dp),
                    shape = appShape(13.dp), contentPadding = PaddingValues(horizontal = 18.dp)) {
                    Text(if (book.cloudOnly) "下载书籍" else if (resume) "继续阅读" else "开始阅读", fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable private fun StatCell(value: String, label: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = Ink)
        Text(label, fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable private fun ListDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Line))
}

/**
 * 书架列表行（P1 · 滑杆式）。
 * 对齐规则：标题顶部 = 封面顶部；进度条底部 = 封面底部；作者紧跟标题自然流。
 * 「最新章节」不再展示；书名最多两行，超出省略号。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable private fun ShelfListRow(book: Book, onOpen: () -> Unit, onLongClick: () -> Unit,
    cloudInProgress: Boolean = false, cloudTaskLabel: String = "", cloudFraction: Float? = null,
    onCancelCloud: (() -> Unit)? = null, cloudCanCancel: Boolean = false, cloudDirty: Boolean = false) {
    val interaction = rememberPressInteraction()
    Row(Modifier.fillMaxWidth().pressScale(interaction)
        .combinedClickable(interactionSource = interaction, indication = null,
            enabled = !book.cloudOnly, onClick = onOpen, onLongClick = onLongClick)
        .testTag("shelf_list_row_${book.id}")) {
        BookCover(book, Modifier.width(56.dp).height(78.dp), null, cloudInProgress, cloudInProgress,
            cloudTaskLabel, cloudFraction, onCancelCloud, cloudCanCancel, cloudDirty)
        Column(Modifier.weight(1f).height(78.dp).padding(start = 14.dp)) {
            Text(book.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 21.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (book.cloudOnly) Muted else Ink,
                modifier = Modifier.testTag("shelf_list_title_${book.id}"))
            val info = listOf(book.author.takeIf { it.isNotBlank() }, chapterLabel(book).takeIf { it.isNotBlank() })
                .filterNotNull().joinToString(" · ")
            if (info.isNotBlank()) Text(info, color = Muted, fontSize = 11.5.sp, lineHeight = 17.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                SliderProgress(book.progress, Modifier.weight(1f))
                Text("${(book.progress * 100).toInt()}", fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    color = Olive, modifier = Modifier.padding(start = 12.dp))
                Text("%", fontSize = 9.5.sp, color = Muted, modifier = Modifier.padding(start = 1.dp, bottom = 2.dp))
            }
        }
    }
}

/** 滑杆式阅读进度（P1）：6dp 圆角轨道，白色圆钮骑在进度尖端；0% 时只有空轨道。 */
@Composable private fun SliderProgress(progress: Float, modifier: Modifier = Modifier) {
    val surface = MaterialTheme.colorScheme.surface
    val olive = Olive                                   // Composable 颜色在绘制前取好
    val line = Line
    val p = progress.coerceIn(0f, 1f)
    Canvas(modifier.height(14.dp)) {
        val th = 6.dp.toPx()
        val y = size.height - th                     // 轨道底部 = 画布底部 = 封面底部
        val r = th / 2
        drawRoundRect(line, Offset(0f, y), Size(size.width, th), CornerRadius(r, r))
        if (p > 0f) {
            val fw = size.width * p
            drawRoundRect(olive, Offset(0f, y), Size(fw, th), CornerRadius(r, r))
            val knob = 6.dp.toPx()
            val cx = fw.coerceIn(knob, size.width - knob)
            drawCircle(surface, knob, Offset(cx, y + r))
            drawCircle(olive, knob, Offset(cx, y + r), style = Stroke(2.dp.toPx()))
        }
    }
}

/**
 * 书架单个书籍格：既承载宫格（3 列）也承载列表（1 列）两种形式的同一本书。
 * 两分支共用稳定 key（book.id），grid↔list 切换时 FLIP 只做新位移与进出场动画。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable private fun GridBook(
    book: Book, grid: Boolean, selectingBackup: Boolean, backupSelection: Set<String>,
    selectBackup: (Book) -> Unit, onOpen: (Book) -> Unit, onLongClick: () -> Unit,
    cloudProgress: CloudTransferProgress?, onCancelCloud: ((Book) -> Unit)?, cloudDirty: Boolean,
    modifier: Modifier = Modifier
) {
    if (grid) {
        Column(modifier.testTag("shelf_grid_cell_${book.id}")) {
            Box {
                // 封面不再挂 ⋯ 与上传钮：单击阅读，长按弹操作面板。
                val coverInteraction = rememberPressInteraction()
                BookCover(book, Modifier.fillMaxWidth().aspectRatio(.80f)
                    .pressScale(coverInteraction)
                    .combinedClickable(interactionSource = coverInteraction, indication = null,
                        enabled = selectingBackup || !book.cloudOnly,
                        onClick = { if (selectingBackup) selectBackup(book) else onOpen(book) },
                        onLongClick = { if (!selectingBackup) onLongClick() }),
                    null, cloudProgress != null, cloudProgress != null, cloudProgress?.stage.orEmpty(),
                    cloudProgress?.fraction, onCancelCloud?.let { { it(book) } },
                    cloudProgress?.cancellable == true, cloudDirty)
                if (selectingBackup) {
                    val picked = book.id in backupSelection
                    // 未选中的勾选圈用玻璃面 + 细描边，而不是纯 surface 圆：纯 surface 在深色封面
                    // 上会糊成一块看不出边界的白/灰圆点。
                    Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp)
                        .liquidGlass(10.dp, fill = if (picked) Olive else null)
                        .border(1.dp, if (picked) Olive else MaterialTheme.colorScheme.outlineVariant, CircleShape)
                        .clickable(interactionSource = rememberPressInteraction(), indication = null) {
                            selectBackup(book)
                        }.testTag("backup_select_${book.id}"),
                        contentAlignment = Alignment.Center) {
                        if (picked) KubaiGlyphIcon(KubaiIcon.CHECK, modifier = Modifier.size(13.dp)
                            .semantics { contentDescription = "已选择《${book.title}》" })
                    }
                } else if (book.isDemo) Surface(Modifier.align(Alignment.TopStart).padding(6.dp), shape = appShape(5.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = .9f)) {
                    Text("示例", fontSize = 9.sp, color = Olive, modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp))
                }
            }
            Text(book.title, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, maxLines = 2,
                overflow = TextOverflow.Ellipsis, lineHeight = 19.sp,
                modifier = Modifier.padding(top = 8.dp).testTag("shelf_book_title_${book.id}")
                    .combinedClickable(interactionSource = rememberPressInteraction(), indication = null,
                        enabled = selectingBackup || !book.cloudOnly,
                        onClick = { if (selectingBackup) selectBackup(book) else onOpen(book) },
                        onLongClick = { if (!selectingBackup) onLongClick() }))
            if (book.author.isNotEmpty()) Text(book.author, fontSize = 11.sp, color = Muted,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.Bottom) {
                Text("${(book.progress * 100).toInt()}%", fontSize = 10.5.sp, color = Olive, fontWeight = FontWeight.Medium)
                Text(chapterLabel(book), fontSize = 10.5.sp, color = Muted, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp))
            }
        }
    } else {
        Column(modifier.testTag("shelf_list_cell_${book.id}")) {
            if (selectingBackup) Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(book.id in backupSelection, { selectBackup(book) },
                    modifier = Modifier.testTag("backup_select_${book.id}"))
                Text(book.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // 与宫格一致：单击阅读，长按弹操作面板；封面不再挂上传钮，行尾不再挂 ⋯。
            ShelfListRow(book,
                onOpen = { if (selectingBackup) selectBackup(book) else onOpen(book) },
                onLongClick = { if (!selectingBackup) onLongClick() },
                cloudInProgress = cloudProgress != null, cloudTaskLabel = cloudProgress?.stage.orEmpty(),
                cloudFraction = cloudProgress?.fraction, onCancelCloud = onCancelCloud?.let { { it(book) } },
                cloudCanCancel = cloudProgress?.cancellable == true, cloudDirty = cloudDirty)
            ListDivider(Modifier.padding(top = 12.dp, start = 86.dp))
        }
    }
}

private const val UNGROUPED_FILTER = "@ungrouped"

/**
 * 单本删除等 PixelCopy 截图的上限（毫秒）。超过就直接走原删除路径——截图宁可不要，
 * 也不能让「移出书架」看起来没反应（窗口不可截时 PixelCopy 可能迟迟不回）。
 */
private const val DeleteSnapshotTimeoutMs = 200L

/**
 * 单本删除前取到的一帧：条目截图 + 条目在容器坐标系里的像素矩形 + 容器的像素尺寸。
 * 三样必须一起拿到才能播 Blocks（见 [DeleteEffectState.start]）；任一拿不到就不播。
 */
private class DeleteShot(val snapshot: ImageBitmap, val rect: Rect, val containerSize: IntSize)

/**
 * 删除前的取景：等确认对话框的窗口与遮罩先消失一帧（否则截到的是被压暗的那条）→ 取条目的
 * 像素几何 → 走 PixelCopy 截图。拿不到（窗口不可截、节点已卸载）返回 null，调用方退回原路径。
 *
 * 唯一让出点是 `withFrameNanos` 与 PixelCopy：页面在等待中离开组合时这里抛
 * [CancellationException]，收尾交给调用方。
 */
private suspend fun captureDeleteShot(container: LayoutCoordinates, item: LayoutCoordinates,
    view: View): DeleteShot? {
    withFrameNanos { }
    val rect = deleteItemRect(container, item)
    val snapshot = withTimeoutOrNull(DeleteSnapshotTimeoutMs) {
        captureDeleteEffectSnapshot(view, item.boundsInWindow())
    } ?: return null
    return DeleteShot(snapshot, rect, IntSize(container.size.width, container.size.height))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable fun Bookshelf(books: List<Book>, query: String, onQuery: (String) -> Unit, onOpen: (Book) -> Unit,
    onDelete: (Book) -> Unit, onImport: () -> Unit, groups: List<ShelfGroup> = emptyList(),
    onCreateGroup: (String) -> Unit = {}, onRenameGroup: (String, String) -> Unit = { _, _ -> },
    onDeleteGroup: (String) -> Unit = {}, onMoveBook: (String, String?) -> Unit = { _, _ -> }, pending: PendingImport? = null,
    onCloud: ((Book) -> Unit)? = null, cloudBusy: Boolean = false, cloudBookId: String? = null,
    cloudTaskLabel: String = "", cloudFraction: Float? = null, onCancelCloud: ((Book) -> Unit)? = null,
    onDeleteCloud: ((Book) -> Unit)? = null, cloudCanCancel: Boolean = false,
    onCloudBatch: ((List<Book>) -> Unit)? = null, onClearAiSpeechCache: ((Book) -> Unit)? = null,
    onRestoreCloudBookInfo: (() -> Unit)? = null, onGenerateSpeech: ((String) -> Unit)? = null,
    onVoiceRoles: ((String) -> Unit)? = null, speechCacheRevision: Int = 0,
    onRemoveWithCloud: ((Book, Boolean) -> Unit)? = null, onClearSpeechWithCloud: ((Book, Boolean) -> Unit)? = null,
    cloudConfigured: Boolean = false, meteredNetwork: Boolean = false,
    cloudTransfers: Map<String, CloudTransferProgress> = emptyMap(),
    cloudDirtyBookIds: Set<String> = emptySet(),
    pendingImports: List<PendingImport> = listOfNotNull(pending),
    onRemoveBatch: ((List<Book>, Boolean) -> Unit)? = null) {
    fun transfer(book: Book) = cloudTransfers[book.id] ?: if (cloudBookId == book.id)
        CloudTransferProgress(cloudTaskLabel, cloudFraction, cloudCanCancel) else null
    var selectingBackup by remember { mutableStateOf(false) }
    var backupSelection by remember { mutableStateOf<Set<String>>(emptySet()) }
    fun selectBackup(book: Book) { backupSelection = if (book.id in backupSelection) backupSelection - book.id else backupSelection + book.id }
    var sort by rememberSaveable { mutableIntStateOf(0) }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var grid by rememberSaveable { mutableStateOf(true) }
    var sortMenu by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Book?>(null) }
    var deletingBatch by remember { mutableStateOf<List<Book>?>(null) }
    var deletingCloud by remember { mutableStateOf<Book?>(null) }
    var clearingAiSpeech by remember { mutableStateOf<Book?>(null) }
    var details by remember { mutableStateOf<Book?>(null) }
    var sheetBook by remember { mutableStateOf<Book?>(null) }
    var groupFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var managingGroups by remember { mutableStateOf(false) }
    var groupEditor by remember { mutableStateOf(false) }
    var editingGroup by remember { mutableStateOf<ShelfGroup?>(null) }
    var groupName by remember { mutableStateOf("") }
    var deletingGroup by remember { mutableStateOf<ShelfGroup?>(null) }
    var moving by remember { mutableStateOf<Book?>(null) }
    // 全局动效门控（减弱动效 / 墨水屏）。网格、分组列表、删除动效共用同一份判断，
    // 所以提到 Bookshelf 这一层，两个作用域都能读到。
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    // 014「卡片删除 · Blocks」：单本删除的离场动效。状态挂在 Bookshelf 这一层（不是网格里），
    // 这样宫格↔列表切换、交叉淡化的重组都不会把正在播的碎块丢掉。
    val deleteEffect = rememberDeleteEffectState()
    val deleteView = LocalView.current
    val deleteScope = rememberCoroutineScope()
    // 列表容器的布局坐标；条目坐标按 book.id 记。两者都在删除前读一次，只有 px（非 dp）。
    var effectContainer by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val effectItemCoordinates = remember { mutableMapOf<String, LayoutCoordinates>() }
    // 014 撤销：单本删除播出去的那张截图按 book.id 留一份（只记走 Blocks 的删除，批量与
    // 云删都不进这张表）。撤销把书放回书架时要用同一张截图调 cancel 把那串碎块收回来。
    val deleteSnapshots = remember { mutableMapOf<String, ImageBitmap>() }
    val groupCounts = remember(books) { books.groupingBy { it.groupId }.eachCount() }
    val displayed = books.filter {
        (it.title.contains(query, true) || it.author.contains(query, true)) &&
            (groupFilter == null || groupFilter == UNGROUPED_FILTER && it.groupId == null || it.groupId == groupFilter) &&
            (filter == 0 || filter == 1 && it.lastReadAt > 0 && it.progress < .999f || filter == 2 && it.progress >= .999f)
    }.let { list -> when (sort) { 1 -> list.sortedBy { it.title }; 2 -> list.sortedByDescending { it.progress }; else -> list.sortedByDescending { maxOf(it.addedAt, it.lastReadAt) } } }
    // 单本删除（长按面板「移出书架」/ 详情页「移出书架」/ 确认对话框）都从这一个入口下刀：
    // 先坐标 → 截图 → start，最后才调删除回调。顺序反过来（先改数据再截图）会截到已经补位
    // 后的画面，碎块就和条目对不上（DeleteEffect.kt 的 KDoc 也写明了这一点）。
    // 拿不到坐标 / 截图、或动效关闭时不抛错：直接走原来的删除路径，条目按 animateItem 淡出。
    // 批量删除、以及勾了「同时删除云端备份」的删除都不接这里，仍走 014 默认的淡出。
    fun removeBookWithEffect(book: Book, remove: () -> Unit) {
        deleteScope.launch {
            // 取景（等帧 → 取像素几何 → PixelCopy）可以取消：页面在等待中离开组合时动效不播，
            // 但删除必须落地。所以取景只往回收结果，副作用（记快照、起动画、删书）统一放到
            // NonCancellable 里做，不在一个已经取消的协程里继续干。
            val shot = try {
                val container = effectContainer?.takeIf { it.isAttached }
                val item = effectItemCoordinates[book.id]?.takeIf { it.isAttached }
                if (motion && container != null && item != null) captureDeleteShot(container, item, deleteView) else null
            } catch (_: CancellationException) {
                // 等帧 / 截图期间被取消：动效不播，删除照旧。
                null
            } catch (_: Exception) {
                // 坐标或截图拿不到（节点已卸载、窗口不可截）：退回原路径。
                null
            }
            withContext(NonCancellable) {
                // 坐标只在删除这一刻用一次；条目马上会卸载，留着就是一条指向死节点的记录。
                effectItemCoordinates.remove(book.id)
                if (shot != null) {
                    // 撤销时拿同一张截图调 cancel 才能准确收回这一条碎块，所以先记再起。
                    deleteSnapshots[book.id] = shot.snapshot
                    deleteEffect.start(shot.snapshot, shot.rect, shot.containerSize)
                }
                remove()
            }
            val snapshot = shot?.snapshot ?: return@launch
            // 碎块只播 1.5s，撤销窗口却有 15s：动效全停之后这张截图就没用了，别一直攥着位图。
            snapshotFlow { deleteEffect.isRunning }.first { !it }
            if (deleteSnapshots[book.id] === snapshot) deleteSnapshots.remove(book.id)
        }
    }
    // 撤销（或删除被拒、同一本书被重新导入）：books 里重新出现刚被移出的 id，说明那张卡片
    // 回来了——拿同一张截图把还在原地炸的碎块立刻收回，别让它压在一张已经存在的卡片上。
    LaunchedEffect(books) {
        if (deleteSnapshots.isEmpty()) return@LaunchedEffect
        val restored = deleteSnapshots.keys.filter { id -> books.any { it.id == id } }
        for (id in restored) deleteSnapshots.remove(id)?.let(deleteEffect::cancel)
    }
    Column(Modifier.fillMaxSize().testTag("bookshelf")) {
        // 搜索框是"叠在内容上的浮层"（原文第 0 节点名的类型），改成玻璃面：
        // 容器与描边交给 liquidGlass，文本框自身只保留焦点色与光标。
        OutlinedTextField(query, onQuery, placeholder = { Text("搜索书名或作者", fontSize = 13.sp, color = Muted) }, singleLine = true,
            leadingIcon = { KubaiGlyphIcon(KubaiIcon.SEARCH, modifier = Modifier.size(19.dp)) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { onQuery("") }) {
                KubaiGlyphIcon(KubaiIcon.CLOSE, modifier = Modifier.size(18.dp))
            } },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp)
                .liquidGlass(13.dp).testTag("shelf_search"), shape = appShape(13.dp),
            colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Color.Transparent, focusedBorderColor = Olive,
                unfocusedContainerColor = Color.Transparent, focusedContainerColor = Color.Transparent))
        Row(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            LazyRow(Modifier.weight(1f), contentPadding = PaddingValues(start = 24.dp, end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(groupFilter == null, { groupFilter = null }, { Text("全部 ${books.size}", fontSize = 12.sp) },
                        modifier = Modifier.testTag("shelf_group_all"))
                }
                item {
                    FilterChip(groupFilter == UNGROUPED_FILTER, { groupFilter = UNGROUPED_FILTER },
                        { Text("未分组 ${groupCounts[null] ?: 0}", fontSize = 12.sp) }, modifier = Modifier.testTag("shelf_group_ungrouped"))
                }
                items(groups, key = { it.id }) { group ->
                    FilterChip(groupFilter == group.id, { groupFilter = group.id },
                        { Text("${group.name} ${groupCounts[group.id] ?: 0}", fontSize = 12.sp) }, modifier = Modifier.testTag("shelf_group_${group.id}"))
                }
            }
            IconButton(onClick = { managingGroups = true }, modifier = Modifier.size(40.dp).testTag("shelf_manage_groups")) {
                KubaiGlyphIcon(KubaiIcon.FOLDER_OPEN, modifier = Modifier.size(21.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, bottom = 12.dp).testTag("shelf_status_filters"), verticalAlignment = Alignment.CenterVertically) {
            ShelfStatusFilter(filter, { filter = it })
            Spacer(Modifier.weight(1f))
            if (onCloudBatch != null || onRemoveBatch != null) {
                IconButton(onClick = { selectingBackup = true },
                    modifier = Modifier.size(34.dp).testTag("shelf_batch_manage")) {
                    KubaiGlyphIcon(KubaiIcon.LIST_CHECKS, modifier = Modifier.size(20.dp))
                }
            }
            if (onRestoreCloudBookInfo != null) IconButton(enabled = !cloudBusy, onClick = onRestoreCloudBookInfo,
                modifier = Modifier.size(34.dp).testTag("shelf_restore_cloud_info")) {
                KubaiGlyphIcon(KubaiIcon.CLOUD_DOWNLOAD, modifier = Modifier.size(20.dp))
            }
            Box {
                IconButton(onClick = { sortMenu = true }, modifier = Modifier.size(34.dp)) {
                    KubaiGlyphIcon(KubaiIcon.ARROW_UP_DOWN, modifier = Modifier.size(20.dp))
                }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    listOf("最近阅读 / 导入", "书名", "阅读进度").forEachIndexed { i, name ->
                        DropdownMenuItem(text = { Text(name, fontSize = 13.sp) }, onClick = { sort = i; sortMenu = false },
                            trailingIcon = { if (sort == i) KubaiGlyphIcon(KubaiIcon.CHECK, modifier = Modifier.size(16.dp)) })
                    }
                }
            }
            IconButton(onClick = { grid = !grid }, modifier = Modifier.size(34.dp)) {
                KubaiGlyphIcon(if (grid) KubaiIcon.LAYOUT_LIST else KubaiIcon.LAYOUT_GRID, modifier = Modifier.size(20.dp))
            }
        }
        if (selectingBackup) {
            val available = displayed.map { it.id }.toSet()
            val selected = books.filter { it.id in backupSelection }
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp).testTag("shelf_backup_actions"),
                verticalAlignment = Alignment.CenterVertically) {
                Text("取消", fontSize = 13.sp, color = Olive, fontWeight = FontWeight.Medium,
                    modifier = Modifier.clip(appShape(8.dp)).clickable {
                        selectingBackup = false; backupSelection = emptySet()
                    }.padding(horizontal = 8.dp, vertical = 8.dp).testTag("shelf_batch_cancel"))
                Text("已选 ${selected.size} 本", fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(start = 10.dp))
                Spacer(Modifier.weight(1f))
                Text("全选", fontSize = 12.sp, color = Muted,
                    modifier = Modifier.clip(appShape(8.dp)).clickable {
                        backupSelection = if (available.isNotEmpty() && backupSelection.containsAll(available))
                            backupSelection - available else backupSelection + available
                    }.padding(horizontal = 8.dp, vertical = 8.dp).testTag("shelf_backup_select_all"))
                IconButton(enabled = selected.isNotEmpty() && !cloudBusy && onCloudBatch != null,
                    onClick = { onCloudBatch?.invoke(selected); selectingBackup = false; backupSelection = emptySet() },
                    modifier = Modifier.size(36.dp).testTag("shelf_batch_transfer").semantics { contentDescription = "上传或下载所选" }) {
                    KubaiGlyphIcon(KubaiIcon.UPLOAD,
                        if (selected.isNotEmpty() && !cloudBusy && onCloudBatch != null) Olive else Muted, Modifier.size(20.dp))
                }
                IconButton(enabled = selected.isNotEmpty() && onRemoveBatch != null,
                    onClick = { deletingBatch = selected },
                    modifier = Modifier.size(36.dp).testTag("shelf_batch_delete").semantics { contentDescription = "删除所选" }) {
                    KubaiGlyphIcon(KubaiIcon.TRASH,
                        if (selected.isNotEmpty() && onRemoveBatch != null) MaterialTheme.colorScheme.error else Muted, Modifier.size(20.dp))
                }
            }
        }
        // 过滤过渡（spec 模式 d）：空态↔结果态用 Crossfade 交叉过渡，结果集内条目用快 tween
        // 进出场。改用 itemFade（220ms ease-in-out）替代 animateItem 默认 Spring——快速连续输入
        // 时 Spring 尾巴会让每条新格各自弹簧抖动、逐格"跳动"逼近，正是"输入卡 animateItem"的来源。
        // 位移重排仍走 MotionTokens.reflow（420ms ease-in-out）。
        Crossfade(targetState = displayed.isEmpty() && pendingImports.isEmpty(),
            animationSpec = if (motion) tween(MotionTokens.FilterFadeMs, easing = MotionTokens.EaseInOut) else snap(),
            label = "shelf_search_filter") { empty ->
            // 两个分支各自声明；结果分支始终是新列表，交叉期内旧列表会淡出、新列表淡入。
            if (empty) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    if (books.isEmpty()) EmptyLibrary(onImport)
                    else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        KubaiGlyphIcon(KubaiIcon.SEARCH, modifier = Modifier.size(34.dp))
                        Text("暂时没有匹配的书", color = Muted, modifier = Modifier.padding(top = 12.dp))
                    }
                }
            } else {
                // 014：Blocks 碎块画在列表之上，容器就是这个 Box——所以格子的
                // onGloballyPositioned 坐标与 deleteItemRect 都相对它（px）。
                Box(Modifier.fillMaxSize().onGloballyPositioned { effectContainer = it }) {
                    // 032：滚动拇指与网格要读同一个 LazyGridState，所以状态提到 Crossfade 之外、
                    // 两种布局共用一份——放在 Crossfade 的 content 里会随布局分支重建，切宫格↔
                    // 列表时滚动位置归零。
                    val gridState = rememberLazyGridState()
                    // 宫格 ↔ 列表是两个不同布局，不是同布局内的重排。原先只切 GridCells 列数，
                    // animateItem 会把每个条目从旧的 3 列位置沿 420ms 飞到新的 1 列位置，
                    // 旧封面临时压在新文字上（图二那种杂乱的重叠）。
                    // 现在按布局分支交叉淡化：旧布局整体淡出、新布局整体淡入，条目不做跨布局位移。
                    // animateItem 只保留给同布局内的排序/过滤重排，那才是它该管的范围。
                    Crossfade(targetState = grid,
                        animationSpec = if (motion) tween(MotionTokens.FilterFadeMs, easing = MotionTokens.EaseInOut) else snap(),
                        label = "shelf_layout") { isGrid ->
                        Box(Modifier.fillMaxSize()) {
                            LazyVerticalGrid(GridCells.Fixed(if (isGrid) 3 else 1), state = gridState,
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(if (isGrid) 18.dp else 0.dp)) {
                                items(pendingImports, key = { "import-${it.id}" }) {
                                    PendingShelfBook(it, modifier = Modifier.animateItem(
                                        fadeInSpec = if (motion) MotionTokens.itemFade else snap(),
                                        fadeOutSpec = if (motion) MotionTokens.itemFade else snap(),
                                        placementSpec = if (motion) MotionTokens.reflow else snap()), grid = isGrid)
                                }
                                items(displayed, key = { it.id }) { book ->
                                    // 条目离开组合（被搜索过滤掉、批量删除、切模式卸载）时把它的坐标
                                    // 摘掉，否则 effectItemCoordinates 会一直攥着指向死节点的引用。
                                    DisposableEffect(book.id) { onDispose { effectItemCoordinates.remove(book.id) } }
                                    GridBook(book, isGrid, selectingBackup, backupSelection, ::selectBackup, onOpen, { sheetBook = book },
                                        transfer(book), onCancelCloud, book.id in cloudDirtyBookIds, modifier = Modifier.animateItem(
                                            fadeInSpec = if (motion) MotionTokens.itemFade else snap(),
                                            fadeOutSpec = if (motion) MotionTokens.itemFade else snap(),
                                            placementSpec = if (motion) MotionTokens.reflow else snap())
                                            // 014：删除前要这一格的容器坐标，按 book.id 记一次。
                                            .onGloballyPositioned { effectItemCoordinates[book.id] = it })
                                }
                            }
                            // 032：贴在内容右缘、排在网格之后，不占布局宽度。网格右内边距已有 16dp，
                            // 正好让出拇指 16dp 命中区，条目不会被拇指盖住点不动。
                            AppScrollThumb(state = gridState, modifier = Modifier.align(Alignment.CenterEnd))
                        }
                    }
                    // 014：碎块层盖在列表之上、不拦手势（无 pointerInput）。
                    DeleteEffectHost(deleteEffect, Modifier.matchParentSize())
                }
            }
        }
    }
    sheetBook?.let { b ->
        val pending = transfer(b)
        BookActionSheet(b, pending, cloudConfigured,
            onDismiss = { sheetBook = null },
            onDetails = { details = b; sheetBook = null },
            onMove = { moving = b; sheetBook = null },
            onSpeech = if (b.hasSpeechText() && onGenerateSpeech != null) { { onGenerateSpeech.invoke(b.id); sheetBook = null } } else null,
            onRoles = if (b.mode == LibraryMode.NOVEL && onVoiceRoles != null) { { onVoiceRoles.invoke(b.id); sheetBook = null } } else null,
            onCloud = onCloud?.let { back -> { back(b); sheetBook = null } },
            onDeleteCloud = if (b.cloudEnabled && onDeleteCloud != null) { { deletingCloud = b; sheetBook = null } } else null,
            onClearCache = if (b.mode == LibraryMode.NOVEL && !b.cloudOnly &&
                (onClearAiSpeechCache != null || onClearSpeechWithCloud != null)) { { clearingAiSpeech = b; sheetBook = null } } else null,
            onDelete = { deleting = b; sheetBook = null })
    }
    deletingBatch?.let { selected ->
        BatchRemoveBooksDialog(selected, speechCacheRevision, cloudConfigured && onRemoveBatch != null, meteredNetwork,
            onConfirm = { includeCloud ->
                onRemoveBatch?.invoke(selected, includeCloud)
                deletingBatch = null; selectingBackup = false; backupSelection = emptySet()
            }, onDismiss = { deletingBatch = null })
    }
    if (managingGroups) {
        AlertDialog(onDismissRequest = { managingGroups = false }, modifier = Modifier.testTag("shelf_groups_dialog"),
            title = { Text("管理分组") }, text = {
                if (groups.isEmpty()) Text("暂无分组", color = Muted)
                else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(groups, key = { it.id }) { group ->
                        // 014 / 027：删除分组这一行原来是瞬间消失，其余行硬跳上来。
                        // 改用与书架条目同一组门控令牌：被删的行 itemFade 淡出，剩下的行 reflow 补位。
                        Row(Modifier.fillMaxWidth().animateItem(
                                fadeInSpec = if (motion) MotionTokens.itemFade else snap(),
                                fadeOutSpec = if (motion) MotionTokens.itemFade else snap(),
                                placementSpec = if (motion) MotionTokens.reflow else snap()),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(group.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${groupCounts[group.id] ?: 0} 本", color = Muted, fontSize = 11.sp)
                            }
                            IconButton(onClick = { editingGroup = group; groupName = group.name; groupEditor = true },
                                modifier = Modifier.testTag("shelf_group_rename_${group.id}")) {
                                KubaiGlyphIcon(KubaiIcon.PEN, modifier = Modifier.size(20.dp))
                            }
                            IconButton(onClick = { deletingGroup = group }, modifier = Modifier.testTag("shelf_group_delete_${group.id}")) {
                                KubaiGlyphIcon(KubaiIcon.TRASH, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }, confirmButton = {
                TextButton(onClick = { editingGroup = null; groupName = ""; groupEditor = true }, modifier = Modifier.testTag("shelf_create_group")) {
                    Text("新建分组")
                }
            }, dismissButton = { TextButton(onClick = { managingGroups = false }) { Text("关闭") } })
    }
    if (groupEditor) {
        AlertDialog(onDismissRequest = { groupEditor = false }, title = { Text(if (editingGroup == null) "新建分组" else "重命名分组") },
            text = { OutlinedTextField(groupName, { groupName = it }, label = { Text("分组名称") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("shelf_group_name_input")) },
            confirmButton = { TextButton(onClick = {
                val name = groupName.trim()
                editingGroup?.let { onRenameGroup(it.id, name) } ?: onCreateGroup(name)
                groupEditor = false
            }, enabled = groupName.isNotBlank()) { Text("保存") } },
            dismissButton = { TextButton(onClick = { groupEditor = false }) { Text("取消") } })
    }
    deletingGroup?.let { group ->
        AlertDialog(onDismissRequest = { deletingGroup = null }, title = { Text("删除分组《${group.name}》？") },
            text = { Text("分组中的书籍将归为未分组，书籍和阅读记录保留。") },
            confirmButton = { TextButton(onClick = {
                onDeleteGroup(group.id)
                if (groupFilter == group.id) groupFilter = null
                deletingGroup = null
            }) { Text("删除分组", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deletingGroup = null }) { Text("取消") } })
    }
    moving?.let { book ->
        AlertDialog(onDismissRequest = { moving = null }, modifier = Modifier.testTag("shelf_move_dialog"),
            title = { Text("移动《${book.title}》") }, text = {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                    item {
                        ShelfMoveChoice("未分组", book.groupId == null, Modifier.testTag("shelf_move_ungrouped")) {
                            onMoveBook(book.id, null); moving = null
                        }
                    }
                    items(groups, key = { it.id }) { group ->
                        ShelfMoveChoice(group.name, book.groupId == group.id, Modifier.testTag("shelf_move_${group.id}")) {
                            onMoveBook(book.id, group.id); moving = null
                        }
                    }
                }
            }, confirmButton = { TextButton(onClick = { moving = null }) { Text("取消") } })
    }
    details?.let { book ->
        val context = LocalContext.current
        val speechCacheBytes by produceState<Long?>(null, book.id, book.mode, speechCacheRevision) {
            if (book.mode == LibraryMode.NOVEL) value = withContext(Dispatchers.IO) { AiSpeechCache(context).bytes(book.id) }
        }
        val characterCount by produceState<Result<Long>?>(null, book.id, book.contentVersion, book.chapters, book.cloudOnly) {
            if (!book.cloudOnly) value = try { Result.success(bookCharacterCount(book)) }
            catch (error: CancellationException) { throw error }
            catch (error: Exception) { Result.failure(error) }
        }
        AlertDialog(onDismissRequest = { details = null }, title = { Text(book.title, fontFamily = FontFamily.Serif) },
            // AlertDialog 的 text slot 自己不会滚动：事实块一多（窄屏降成一列更高）就会被裁掉，
            // 033 §7「nothing is cut」。内容整体可滚，dialog 高度由它自己受的约束决定。
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // 033：原先 10 行「XX：值」权重全一样，扫读时分不出主次。短事实（格式 / 目录 /
                // 字数 / 进度 / 分组 / 存储 / 云端备份 / 语音缓存）排成两列事实块——标签在上、
                // 值在下、列对齐，去掉「XX：」前缀；作者与最新章节这类长文本仍占整行。
                if (book.author.isNotEmpty()) BookFactLine("作者", book.author)
                val facts = buildList {
                    add(BookFact("格式", book.format.name + if (book.isDemo) " · 原创示例" else ""))
                    add(BookFact("目录", "${book.chapters.size} 章"))
                    add(BookFact("总字数", when {
                        book.cloudOnly -> "下载后统计"
                        characterCount == null -> "统计中…"
                        characterCount!!.isFailure -> "统计失败"
                        else -> "${characterCount!!.getOrThrow()} 字"
                    }, tag = "book_character_count"))
                    add(BookFact("进度", "第 ${book.chapterIndex + 1} 章 · ${(book.progress * 100).toInt()}%"))
                    add(BookFact("分组", groups.firstOrNull { it.id == book.groupId }?.name ?: "未分组"))
                    if (!book.isDemo) add(BookFact("存储", when {
                        book.cloudOnly -> "云端，尚未下载"
                        book.sourceLinked -> "引用原文件"
                        else -> "应用内保存"
                    }))
                    if (book.mode == LibraryMode.NOVEL) add(BookFact("AI 语音缓存",
                        speechCacheBytes?.let { android.text.format.Formatter.formatShortFileSize(context, it) }
                            ?: "统计中…", tag = "book_ai_speech_cache_size"))
                    if (book.cloudBackupAt > 0) add(BookFact("云端备份",
                        SimpleDateFormat("yyyy.MM.dd HH:mm", Locale.CHINA).format(Date(book.cloudBackupAt))))
                }
                BookFactGrid(facts)
                BookFactLine("最新章节", book.chapters.lastOrNull()?.title.orEmpty().ifBlank { "—" }, maxLines = 2)
                Text("导入于 ${SimpleDateFormat("yyyy.MM.dd", Locale.CHINA).format(Date(book.addedAt))}", fontSize = 11.sp, color = Muted)
            } }, confirmButton = { TextButton(onClick = {
                details = null
                if (book.cloudOnly) onCloud?.invoke(book) else onOpen(book)
            }, enabled = !book.cloudOnly || onCloud != null && !cloudBusy && transfer(book) == null) { Text(if (book.cloudOnly) "下载书籍" else "阅读") } },
            dismissButton = { TextButton(onClick = { details = null; deleting = book }) { Text("移出书架", color = MaterialTheme.colorScheme.error) } })
    }
    deleting?.let { book ->
        val context = LocalContext.current
        val bytes by produceState<Result<Long>?>(null, book.id, book.contentVersion, speechCacheRevision) {
            value = try { Result.success(withContext(Dispatchers.IO) { localBookStorageBytes(context, book) }) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { Result.failure(failure) }
        }
        CleanupDialog("移出《${book.title}》？", "删除本应用中的书籍缓存、AI 音频、阅读进度及标注。原始外部文件保留，不计入本地占用。",
            bytes?.getOrNull(), cloudConfigured && onRemoveWithCloud != null, meteredNetwork,
            "勾选后删除该书整本云端备份，包括书籍文件及其阅读记录。", onConfirm = { cloud ->
                // 014：确认移出＝单本删除。先把对话框收掉，再走「截图 → start → 才删」的顺序：
                // 数据在截完图之后才改，碎块才对得上画面。
                deleting = null
                val remove = { if (onRemoveWithCloud != null) onRemoveWithCloud(book, cloud) else onDelete(book) }
                // 勾了「同时删除云端备份」时不播 Blocks：VM 走的是异步云删，卡片不会立刻消失，
                // 碎块炸完了那张卡还杵在原处（删失败更难看）。这条路径交给原有的淡出 / 云锁反馈。
                if (cloud) remove() else removeBookWithEffect(book, remove)
            }, onDismiss = { deleting = null }, tag = "shelf_remove_book", confirmLabel = "移出", sizeError = bytes?.isFailure == true)
    }
    deletingCloud?.let { book ->
        AlertDialog(onDismissRequest = { deletingCloud = null }, modifier = Modifier.testTag("shelf_delete_cloud_dialog"),
            title = { Text("删除《${book.title}》的云端文件？") },
            text = { Text("云端的书籍文件及阅读记录将删除，并关闭该书的自动备份。" +
                if (book.cloudOnly) "尚未下载的书架占位也将移除。" else "本地书籍、阅读进度和标注保留。") },
            confirmButton = { TextButton(onClick = { onDeleteCloud?.invoke(book); deletingCloud = null },
                enabled = !cloudBusy && transfer(book) == null, modifier = Modifier.testTag("shelf_delete_cloud_confirm")) {
                Text("删除云端文件", color = MaterialTheme.colorScheme.error)
            } },
            dismissButton = { TextButton(onClick = { deletingCloud = null }, modifier = Modifier.testTag("shelf_delete_cloud_cancel")) { Text("取消") } })
    }
    clearingAiSpeech?.let { book ->
        val context = LocalContext.current
        val bytes by produceState<Result<Long>?>(null, book.id, speechCacheRevision) {
            value = try { Result.success(withContext(Dispatchers.IO) { AiSpeechCache(context).bytes(book.id) }) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { Result.failure(failure) }
        }
        CleanupDialog("清理《${book.title}》的 AI 语音缓存？", "删除该书已生成的 AI 音频，下次朗读时重新生成。书籍、阅读进度和标注保留。",
            bytes?.getOrNull(), cloudConfigured && onClearSpeechWithCloud != null, meteredNetwork,
            "云端 AI 音频占用：0 B。AI 音频仅保存在本机，勾选也不会删除云端书籍或阅读记录。", onConfirm = { cloud ->
                if (onClearSpeechWithCloud != null) onClearSpeechWithCloud(book, cloud) else onClearAiSpeechCache?.invoke(book)
                clearingAiSpeech = null
            }, onDismiss = { clearingAiSpeech = null }, tag = "shelf_clear_ai_speech", sizeError = bytes?.isFailure == true)
    }
}

/** 书籍详情里的一条短事实（033 §3/§4）：标签在上、值在下，去掉「XX：」前缀。 */
private class BookFact(val label: String, val value: String, val tag: String = "")

@Composable private fun BookFactCell(fact: BookFact, modifier: Modifier = Modifier) {
    // 标签与值是两个独立 Text，读屏默认念成两条；mergeDescendants 把它们合成一条
    // 「总字数，1234 字」。testTag 挂在合并后的这个节点上——挂在子节点上会被合掉、查不到。
    Column(modifier
        .then(if (fact.tag.isEmpty()) Modifier else Modifier.testTag(fact.tag))
        .semantics(mergeDescendants = true) {}) {
        Text(fact.label, fontSize = 11.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(fact.value, fontSize = 13.5.sp, color = Ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp))
    }
}

/** 整行的长文本块（作者、最新章节）：同样标签在上，但值独占一行、可折两行。 */
@Composable private fun BookFactLine(label: String, value: String, maxLines: Int = 1) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, fontSize = 11.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, fontSize = 13.5.sp, color = Ink, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp))
    }
}

/**
 * 事实块网格：每格等宽（weight），奇数条补一个空位保持列对齐；行内各格顶部对齐，值折行时
 * 不会把邻格带偏。宽度不够（窄屏 / 小屏分屏）时两列会把「第 3 章 · 42%」这类值挤成省略号，
 * 落到 260dp 以下就降一列，宁可长一点也不切字。
 */
@Composable private fun BookFactGrid(facts: List<BookFact>, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = if (maxWidth < 260.dp) 1 else 2
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            facts.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.Top) {
                    row.forEach { fact -> BookFactCell(fact, Modifier.weight(1f)) }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable private fun BatchRemoveBooksDialog(books: List<Book>, speechCacheRevision: Int, cloudConfigured: Boolean,
    meteredNetwork: Boolean, onConfirm: (Boolean) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var includeCloud by remember(books) { mutableStateOf(false) }
    var allowMetered by remember(books) { mutableStateOf(false) }
    val sizes by produceState<Map<String, Result<Long>>?>(null, books, speechCacheRevision) {
        value = withContext(Dispatchers.IO) {
            books.associate { book -> book.id to try { Result.success(localBookStorageBytes(context, book)) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { Result.failure(failure) } }
        }
    }
    val ready = sizes?.let { measured -> books.all { measured[it.id]?.isSuccess == true } } == true
    val cloud = includeCloud && cloudConfigured
    val canRemove = ready && (!cloud || !meteredNetwork || allowMetered)
    fun sizeLabel(bytes: Result<Long>?): String = when {
        bytes == null -> "统计中…"
        bytes.isFailure -> "统计失败"
        else -> android.text.format.Formatter.formatShortFileSize(context, bytes.getOrThrow())
    }
    AlertDialog(onDismissRequest = onDismiss, modifier = Modifier.testTag("shelf_batch_remove_dialog"),
        title = { Text("删除选中的 ${books.size} 本书？") }, text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { Text("删除本应用中的书籍缓存、AI 音频、阅读进度及标注。原始外部文件保留，不计入本地占用。",
                    style = MaterialTheme.typography.bodySmall) }
                items(books, key = { it.id }) { book ->
                    Column(Modifier.fillMaxWidth()) {
                        Text(book.title, style = MaterialTheme.typography.bodyMedium)
                        Text("本地占用：${sizeLabel(sizes?.get(book.id))}", style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.testTag("shelf_batch_remove_${book.id}_space"), color = Muted)
                        if (book.cloudOnly) Text("待下载占位：仅统计本地占位缓存，云端原文件未计入本地占用。",
                            style = MaterialTheme.typography.bodySmall, color = Muted)
                    }
                }
                item {
                    Text("本地占用合计：" + when {
                        sizes == null -> "统计中…"
                        !ready -> "统计失败，请取消后重试"
                        else -> android.text.format.Formatter.formatShortFileSize(context, sizes!!.values.sumOf { it.getOrThrow() })
                    }, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("shelf_batch_remove_space"))
                }
                item {
                    Row(Modifier.fillMaxWidth().clickable(interactionSource = rememberPressInteraction(), indication = null,
                        enabled = cloudConfigured) { includeCloud = !includeCloud; allowMetered = false },
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(cloud, { includeCloud = it; allowMetered = false }, enabled = cloudConfigured,
                            modifier = Modifier.testTag("shelf_batch_remove_cloud"))
                        Text("同时删除云端备份", style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(if (cloud) "同时删除所选书籍的云端正文和阅读记录，并关闭其自动备份。"
                        else "仅移除本地书籍及记录，云端正文和记录保留。", style = MaterialTheme.typography.bodySmall, color = Muted)
                    if (!cloudConfigured) Text("配置 WebDAV 网盘后可同步删除云端备份。", style = MaterialTheme.typography.bodySmall, color = Muted)
                }
                if (cloud && meteredNetwork) item {
                    Row(Modifier.fillMaxWidth().clickable { allowMetered = !allowMetered }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(allowMetered, { allowMetered = it }, modifier = Modifier.testTag("shelf_batch_remove_metered"))
                        Text("当前为计费网络，允许本次云端操作", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }, confirmButton = {
            TextButton(enabled = canRemove, onClick = { onConfirm(cloud) }, modifier = Modifier.testTag("shelf_batch_remove_confirm")) {
                Text("删除", color = if (canRemove) MaterialTheme.colorScheme.error else Muted)
            }
        }, dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("shelf_batch_remove_cancel")) { Text("取消") }
        })
}

@Composable private fun PendingShelfBook(pending: PendingImport, grid: Boolean, modifier: Modifier = Modifier) {
    val fraction = pending.progress?.fraction?.coerceIn(0f, 1f)
    val stage = if (pending.queued) "等待导入" else pending.progress?.stage ?: "准备导入"
    val cover: @Composable () -> Unit = {
        Box((if (grid) Modifier.fillMaxWidth().aspectRatio(.80f) else Modifier.width(56.dp).height(78.dp))
            .clip(appShape(8.dp))
            .testTag("pending_import_cover"), contentAlignment = Alignment.Center) {
            ImportLoadingCover(pending, Modifier.fillMaxSize())
        }
    }
    val description: @Composable () -> Unit = {
        Text(pending.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stage, Modifier.weight(1f), fontSize = 11.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            fraction?.let { Text("${(it * 100).toInt()}%", fontSize = 11.sp, color = Olive, modifier = Modifier.padding(start = 6.dp)) }
        }
        pending.progress?.currentItem?.takeIf { it.isNotBlank() }?.let {
            Text(it, fontSize = 10.sp, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        }
        if (pending.completed > 0) Text("已导入 ${pending.completed} 本，可直接阅读", fontSize = 10.sp, color = Olive,
            modifier = Modifier.padding(top = 4.dp))
    }
    if (grid) Column(Modifier.testTag("pending_import_book")) {
        cover()
        Column(Modifier.fillMaxWidth().padding(top = 11.dp)) { description() }
    } else Row(Modifier.fillMaxWidth().testTag("pending_import_book"), verticalAlignment = Alignment.CenterVertically) {
        cover()
        Column(Modifier.weight(1f).padding(start = 15.dp)) { description() }
    }
}

@Composable private fun ShelfMoveChoice(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val interaction = rememberPressInteraction()
    Row(modifier.fillMaxWidth().pressTint(interaction, 10.dp)
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
        .padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (selected) KubaiGlyphIcon(KubaiIcon.CHECK, modifier = Modifier.size(20.dp))
    }
}

internal data class BookCoverIdentity(
    val path: String?, val cloudOnly: Boolean, val contentVersion: Int, val cloudBackupAt: Long
)

internal val LocalBookCoverCache = staticCompositionLocalOf<BookCoverBitmapCache?> { null }

internal class BookCoverBitmapCache(maxBytes: Int = 8 * 1024 * 1024) {
    private data class SourceStamp(val modified: Long, val length: Long)
    private data class Entry(val stamp: SourceStamp, val bitmap: Bitmap)
    private val entries = object : LruCache<BookCoverIdentity, Entry>(maxBytes) {
        override fun sizeOf(key: BookCoverIdentity, value: Entry) = value.bitmap.allocationByteCount
        // Evicted bitmaps can still be drawn by a composed Image. Let GC release them safely.
    }

    fun peek(identity: BookCoverIdentity): Bitmap? = entries.get(identity)?.bitmap

    // Called on Dispatchers.IO only: filesystem metadata and decoding must never block composition.
    fun load(identity: BookCoverIdentity): Bitmap? {
        val file = identity.path?.let { java.io.File(it) } ?: return null
        val cached = entries.get(identity)
        if (!file.exists()) return cached?.bitmap
        val stamp = SourceStamp(file.lastModified(), file.length())
        if (cached != null && cached.stamp == stamp) return cached.bitmap
        val decoded = BitmapLoader.decodeThumbnail(file) ?: return null
        val bitmap = if (identity.cloudOnly) try { cloudBookCover(decoded) } finally { decoded.recycle() } else decoded
        // Only the short LruCache operations synchronize; decoding never holds the cache lock.
        entries.put(identity, Entry(stamp, bitmap))
        return bitmap
    }
}

/** 无封面时的几何封面配色（底色 / 山色 / 天体色），按书名稳定选取。 */
@Composable fun BookCover(book: Book, modifier: Modifier = Modifier, onCloud: (() -> Unit)? = null,
    cloudBusy: Boolean = false, cloudInProgress: Boolean = false, cloudTaskLabel: String = "", cloudFraction: Float? = null,
    onCancelCloud: (() -> Unit)? = null, cloudCanCancel: Boolean = false, cloudDirty: Boolean = false) {
    val suppliedCache = LocalBookCoverCache.current
    val cache = suppliedCache ?: remember { BookCoverBitmapCache() }
    val identity = remember(book.coverPath, book.cloudOnly, book.contentVersion, book.cloudBackupAt) {
        BookCoverIdentity(book.coverPath, book.cloudOnly, book.contentVersion, book.cloudBackupAt)
    }
    // A new source must not display the previous book's bitmap while its IO is pending.
    val bitmap = key(cache, identity) {
        val image by produceState(cache.peek(identity), cache, identity) {
            value = withContext(Dispatchers.IO) { cache.load(identity) }
        }
        image
    }
    // 没有封面文件时用纸色竖排：书名竖写、细线内框，靠排版而不是插画。
    val (paper, ink) = coverPaper(book.title)
    val base = Color(paper)
    val inkColor = Color(ink)
    val coverShape = appShape(8.dp)
    Box(modifier.appPanel(coverShape, base).clip(coverShape)) {
        if (bitmap != null) Image(bitmap!!.asImageBitmap(), "《${book.title}》封面", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Box(Modifier.fillMaxSize()) {
            Canvas(Modifier.fillMaxSize()) {
                val inset = size.width * .08f
                drawRoundRect(inkColor.copy(alpha = .15f),
                    topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                    size = androidx.compose.ui.geometry.Size(size.width - inset * 2, size.height - inset * 2),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(1f))
                drawLine(inkColor.copy(alpha = .25f),
                    androidx.compose.ui.geometry.Offset(size.width * .30f, size.height * .30f),
                    androidx.compose.ui.geometry.Offset(size.width * .30f, size.height * .70f), 1f)
            }
            BookCoverTypography(book.title, book.author, inkColor)
        }
        if (book.cloudOnly) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = .22f))
            .testTag("cloud_book_cover_${book.id}"))
        if (cloudInProgress) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = .82f))) {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                        val indicator = Modifier.size(34.dp).testTag("cloud_book_progress_${book.id}")
                        if (cloudFraction == null) CircularProgressIndicator(indicator, color = Olive, trackColor = Line, strokeWidth = 3.dp)
                        else CircularProgressIndicator(progress = { cloudFraction.coerceIn(0f, 1f) }, modifier = indicator,
                            color = Olive, trackColor = Line, strokeWidth = 3.dp)
                        if (cloudFraction != null) Text("${(cloudFraction.coerceIn(0f, 1f) * 100).toInt()}%",
                            fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = Olive)
                    }
                    Text(cloudTaskLabel, fontSize = 9.sp, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp))
                }
                if (cloudCanCancel && onCancelCloud != null) Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(22.dp)
                    .background(MaterialTheme.colorScheme.surface, CircleShape)
                    .clickable(interactionSource = rememberPressInteraction(), indication = null, onClick = onCancelCloud)
                    .testTag("cloud_book_cancel_${book.id}")
                    .semantics { contentDescription = "取消上传《${book.title}》" }, contentAlignment = Alignment.Center) {
                    KubaiGlyphIcon(KubaiIcon.CLOSE, modifier = Modifier.size(14.dp))
                }
            }
        }
        if (onCloud != null) {
            Surface(Modifier.align(Alignment.BottomEnd).padding(3.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = .92f), shape = CircleShape) {
                IconButton(onClick = onCloud, enabled = !cloudBusy, modifier = Modifier.size(32.dp).testTag("cloud_book_${book.id}")) {
                    val needsUpdate = book.cloudEnabled && !book.cloudOnly && cloudDirty
                    val glyph = if (book.cloudOnly) KubaiIcon.DOWNLOAD else if (needsUpdate) KubaiIcon.ROTATE_CW
                        else if (book.cloudEnabled) KubaiIcon.CLOUD_CHECK else KubaiIcon.UPLOAD
                    val description = if (book.cloudOnly) "下载《${book.title}》" else if (needsUpdate) "更新《${book.title}》云端备份" else "备份《${book.title}》"
                    KubaiGlyphIcon(glyph, alpha = if (book.cloudEnabled || book.cloudOnly) 1f else .55f,
                        modifier = Modifier.size(19.dp).semantics { contentDescription = description }
                            .testTag(if (needsUpdate) "cloud_book_dirty_${book.id}" else if (book.cloudEnabled && !book.cloudOnly)
                                "cloud_book_synced_${book.id}" else "cloud_book_action_${book.id}"))
                }
            }
        }
    }
}

@Composable fun EmptyLibrary(onImport: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(appShape(18.dp)).background(MaterialTheme.colorScheme.secondaryContainer).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        KubaiGlyphIcon(KubaiIcon.READ, modifier = Modifier.size(42.dp))
        Text("暂无书籍", fontFamily = FontFamily.Serif, fontSize = 18.sp, modifier = Modifier.padding(top = 17.dp))
        Text("从本地导入小说、漫画或 PDF", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 9.dp))
        Button(onClick = onImport, modifier = Modifier.padding(top = 20.dp), shape = appShape(10.dp)) {
            KubaiGlyphIcon(KubaiIcon.PLUS_SQUARE, modifier = Modifier.size(17.dp))
            Text("导入第一本书", fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))
        }
    }
}

private fun chapterLabel(book: Book): String = book.chapters.getOrNull(book.chapterIndex)?.title ?: "尚未开始"
private fun relativeTime(time: Long): String {
    if (time == 0L) return "尚未阅读"
    val minutes = (System.currentTimeMillis() - time).coerceAtLeast(0) / 60000
    return when { minutes < 1 -> "刚刚"; minutes < 60 -> "${minutes} 分钟前"; minutes < 1440 -> "${minutes / 60} 小时前"; else -> "${minutes / 1440} 天前" }
}

/* ---------------- 长按操作面板 ---------------- */

/**
 * 书架状态筛选：全部 / 在读 / 读完。
 *
 * 原来只是三个可点文字，按下时默认涟漪会在整行铺一层灰底，切选项也没有任何过渡。
 * 现在是一排等宽格 + 一块滑动的浅色胶囊：选中块随 filter 连续滑动，文字颜色渐变。
 */
@Composable private fun ShelfStatusFilter(filter: Int, onFilter: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    val options = listOf("全部", "在读", "读完")
    val slot by animateFloatAsState(filter.toFloat(), if (motion) MotionTokens.pill else snap(), label = "shelf_filter_slot")
    val cellW = 56.dp
    val cellH = 30.dp
    val pillFill = colors.primaryContainer
    Row(Modifier.height(cellH).clip(appShape(10.dp))
        .drawBehind {
            val w = cellW.toPx()
            drawRoundRect(pillFill, Offset(slot * w, 0f), Size(w, size.height),
                CornerRadius(10.dp.toPx()))
        }, verticalAlignment = Alignment.CenterVertically) {
        options.forEachIndexed { i, label ->
            val selected = filter == i
            val ink by animateColorAsState(if (selected) colors.primary else colors.onSurfaceVariant,
                tween(200, easing = MotionTokens.EaseInOut), label = "shelf_filter_ink_$i")
            val interaction = remember { MutableInteractionSource() }
            Box(Modifier.width(cellW).fillMaxHeight()
                .selectable(selected, interactionSource = interaction, indication = null,
                    role = Role.Tab, onClick = { if (!selected) onFilter(i) })
                .testTag("shelf_filter_$i"), contentAlignment = Alignment.Center) {
                Text(label, fontSize = 12.sp, color = ink,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

private data class SheetAction(val icon: KubaiIcon, val title: String, val value: String = "", val onClick: () -> Unit)

/**
 * 长按书架卡片弹出的操作面板。动作与原来的 ShelfBookMenu 一一对应，
 * 只是从下拉菜单换成带状态值、分组与危险区的底部面板。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun BookActionSheet(book: Book, pending: CloudTransferProgress?, cloudConfigured: Boolean,
    onDismiss: () -> Unit, onDetails: () -> Unit, onMove: () -> Unit, onSpeech: (() -> Unit)?,
    onRoles: (() -> Unit)?, onCloud: (() -> Unit)?, onDeleteCloud: (() -> Unit)?, onClearCache: (() -> Unit)?,
    onDelete: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag("book_action_sheet")) {
        Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
            // 级联（spec f）：头部 → 快捷操作 → 存储区 → 危险区，依次淡入上移，行序号稳定。
            StaggeredReveal(order = 0) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.Top) {
                    BookCover(book, Modifier.width(52.dp).height(72.dp))
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(book.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        Text(book.author.ifBlank { book.format.name }, fontSize = 12.sp, color = Muted,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                        Text("${chapterLabel(book)} · ${(book.progress * 100).toInt()}%", fontSize = 11.5.sp,
                            color = Olive, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
            HorizontalDivider(Modifier.padding(top = 14.dp), color = Line)
            StaggeredReveal(order = 1) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 12.dp)) {
                    SheetQuick(KubaiIcon.INFO, "书籍信息", Modifier.weight(1f), onDetails)
                    SheetQuick(KubaiIcon.FOLDER_OPEN, "移动分组", Modifier.weight(1f), onMove)
                    onSpeech?.let { SheetQuick(KubaiIcon.AUDIO_LINES, "AI 语音", Modifier.weight(1f), it) }
                    onRoles?.let { SheetQuick(KubaiIcon.MIC, "角色音色", Modifier.weight(1f), it) }
                }
            }
            HorizontalDivider(color = Line)

            val rows = buildList {
                onCloud?.let {
                    add(SheetAction(KubaiIcon.CLOUD_UPLOAD, if (book.cloudOnly) "下载到本机" else "备份到云端",
                        pending?.stage ?: if (book.cloudOnly) "" else if (cloudConfigured) "已连接" else "未配置", it))
                }
                onDeleteCloud?.let { add(SheetAction(KubaiIcon.CLOUD_FOG, "删除云端文件", "", it)) }
                onClearCache?.let { add(SheetAction(KubaiIcon.SPARKLE, "清理 AI 语音缓存", "", it)) }
            }
            if (rows.isNotEmpty()) {
                StaggeredReveal(order = 2) {
                    Text("存储与云端", fontSize = 11.5.sp, color = Muted,
                        modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 8.dp))
                    Column(Modifier.padding(horizontal = 16.dp).clip(appShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                        rows.forEachIndexed { i, action ->
                            if (i > 0) HorizontalDivider(Modifier.padding(start = 52.dp, end = 14.dp), color = Line)
                            SheetRow(action)
                        }
                    }
                }
            }
            StaggeredReveal(order = 3) {
                val removeInteraction = rememberPressInteraction()
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)
                    .clip(appShape(14.dp)).background(MaterialTheme.colorScheme.error.copy(alpha = .08f))
                    .clickable(interactionSource = removeInteraction, indication = null, onClick = onDelete)
                    .padding(horizontal = 14.dp, vertical = 13.dp).testTag("sheet_remove_book"),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(34.dp).background(MaterialTheme.colorScheme.error.copy(alpha = .12f), appShape(10.dp)),
                        contentAlignment = Alignment.Center) {
                        KubaiGlyphIcon(KubaiIcon.TRASH, modifier = Modifier.size(18.dp))
                    }
                    Text("移出书架", color = MaterialTheme.colorScheme.error, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
    }
}

@Composable private fun SheetQuick(icon: KubaiIcon, label: String, modifier: Modifier = Modifier,
    onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = rememberPressInteraction()
    Column(modifier.clip(appShape(12.dp)).pressTint(interaction, 12.dp)
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
        .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(44.dp).background(colors.primary.copy(alpha = .09f), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center) {
            KubaiGlyphIcon(icon, modifier = Modifier.size(22.dp))
        }
        Text(label, fontSize = 11.5.sp, maxLines = 1, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable private fun SheetRow(action: SheetAction) {
    val colors = MaterialTheme.colorScheme
    val interaction = rememberPressInteraction()
    Row(Modifier.fillMaxWidth().pressTint(interaction, 12.dp)
        .clickable(interactionSource = interaction, indication = null, onClick = action.onClick)
        .padding(start = 14.dp, end = 12.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(32.dp).background(colors.onSurface.copy(alpha = .05f), appShape(9.dp)),
            contentAlignment = Alignment.Center) {
            KubaiGlyphIcon(action.icon, modifier = Modifier.size(18.dp))
        }
        Text(action.title, Modifier.weight(1f).padding(start = 12.dp), fontSize = 13.5.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (action.value.isNotEmpty()) Text(action.value, fontSize = 11.5.sp, color = Muted,
            modifier = Modifier.padding(end = 4.dp))
        RowChevron(Muted.copy(alpha = .75f))
    }
}
