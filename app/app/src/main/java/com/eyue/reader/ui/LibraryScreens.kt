package com.eyue.reader.ui

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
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
    // 续读卡已经展示这一本，最近阅读不再重复；没有其它记录时整块不出现。
    val recent = history.filter { it.id != featured?.id }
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
        if (recent.isNotEmpty()) item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("最近阅读", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text("  ${recent.size}", fontSize = 13.sp, color = Muted)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onShelf, contentPadding = PaddingValues(0.dp)) {
                    Text("查看书架", fontSize = 12.sp); Icon(Icons.Outlined.ChevronRight, null, Modifier.size(15.dp))
                }
            }
        }
        if (recent.isNotEmpty()) items(recent.take(6), key = { it.id }) { book -> HistoryRow(book, { onOpen(book) },
            onCloud?.let { { it(book) } }, cloudBusy || transfer(book) != null, transfer(book) != null,
            transfer(book)?.stage.orEmpty(), transfer(book)?.fraction,
            onCancelCloud?.let { { it(book) } }, transfer(book)?.cancellable == true, book.id in cloudDirtyBookIds) }
    }
}

@Composable private fun FeaturedBook(book: Book, resume: Boolean, onOpen: () -> Unit, onCloud: (() -> Unit)?,
    cloudBusy: Boolean, cloudInProgress: Boolean, cloudTaskLabel: String, cloudFraction: Float?,
    onCancelCloud: (() -> Unit)?, cloudCanCancel: Boolean, cloudDirty: Boolean) {
    val interaction = remember(book.id) { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val motion = LocalAppMotionEnabled.current
    val scale by animateFloatAsState(if (pressed) .98f else 1f,
        if (motion) spring(dampingRatio = .75f, stiffness = 700f) else snap(), label = "featured-cover")
    val pct = (book.progress.coerceIn(0f, 1f) * 100).toInt()
    Column(Modifier.fillMaxWidth().clip(appShape(20.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(16.dp)) {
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

@Composable fun HistoryRow(book: Book, onOpen: () -> Unit, onCloud: (() -> Unit)? = null, cloudBusy: Boolean = false,
    cloudInProgress: Boolean = false, cloudTaskLabel: String = "", cloudFraction: Float? = null,
    onCancelCloud: (() -> Unit)? = null, cloudCanCancel: Boolean = false, cloudDirty: Boolean = false) {
    Row(Modifier.fillMaxWidth().clickable(enabled = !book.cloudOnly, onClick = onOpen), verticalAlignment = Alignment.CenterVertically) {
        BookCover(book, Modifier.width(44.dp).height(66.dp), onCloud, cloudBusy, cloudInProgress, cloudTaskLabel, cloudFraction,
            onCancelCloud, cloudCanCancel, cloudDirty)
        Column(Modifier.weight(1f).padding(start = 15.dp)) {
            Text(book.title, fontWeight = FontWeight.Medium, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(book.author, chapterLabel(book)).filter { it.isNotBlank() }.joinToString(" · "),
                color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${relativeTime(book.lastReadAt)} · 第 ${book.chapterIndex + 1}/${book.chapters.size} 章 · ${(book.progress * 100).toInt()}%",
                color = Olive, fontSize = 10.sp, modifier = Modifier.padding(top = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (book.cloudOnly) Text("待下载", color = Muted, fontSize = 10.sp)
        else Icon(Icons.Outlined.ChevronRight, "继续阅读", tint = Muted, modifier = Modifier.size(20.dp))
    }
}

private const val UNGROUPED_FILTER = "@ungrouped"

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
    val groupCounts = remember(books) { books.groupingBy { it.groupId }.eachCount() }
    val displayed = books.filter {
        (it.title.contains(query, true) || it.author.contains(query, true)) &&
            (groupFilter == null || groupFilter == UNGROUPED_FILTER && it.groupId == null || it.groupId == groupFilter) &&
            (filter == 0 || filter == 1 && it.lastReadAt > 0 && it.progress < .999f || filter == 2 && it.progress >= .999f)
    }.let { list -> when (sort) { 1 -> list.sortedBy { it.title }; 2 -> list.sortedByDescending { it.progress }; else -> list.sortedByDescending { maxOf(it.addedAt, it.lastReadAt) } } }
    Column(Modifier.fillMaxSize().testTag("bookshelf")) {
        OutlinedTextField(query, onQuery, placeholder = { Text("搜索书名或作者", fontSize = 13.sp, color = Muted) }, singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(19.dp)) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { onQuery("") }) { Icon(Icons.Outlined.Close, "清空") } },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp).testTag("shelf_search"), shape = appShape(13.dp),
            colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Line, focusedBorderColor = Olive,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface, focusedContainerColor = MaterialTheme.colorScheme.surface))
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
                Icon(Icons.Outlined.FolderOpen, "管理分组", Modifier.size(21.dp), tint = Muted)
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, bottom = 12.dp).testTag("shelf_status_filters"), verticalAlignment = Alignment.CenterVertically) {
            listOf("全部", "在读", "读完").forEachIndexed { i, label ->
                Text(label, fontSize = 12.sp, color = if (filter == i) Olive else Muted,
                    fontWeight = if (filter == i) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.clip(appShape(9.dp)).clickable { filter = i }.padding(end = 19.dp, top = 8.dp, bottom = 8.dp))
            }
            Spacer(Modifier.weight(1f))
            if (onCloudBatch != null || onRemoveBatch != null) {
                IconButton(onClick = { selectingBackup = true },
                    modifier = Modifier.size(34.dp).testTag("shelf_batch_manage")) {
                    Icon(Icons.Outlined.Checklist, "批量管理", Modifier.size(20.dp), tint = Muted)
                }
            }
            if (onRestoreCloudBookInfo != null) IconButton(enabled = !cloudBusy, onClick = onRestoreCloudBookInfo,
                modifier = Modifier.size(34.dp).testTag("shelf_restore_cloud_info")) {
                Icon(Icons.Outlined.CloudDownload, "还原书籍信息", Modifier.size(20.dp), tint = Muted)
            }
            Box {
                IconButton(onClick = { sortMenu = true }, modifier = Modifier.size(34.dp)) { Icon(Icons.Outlined.Sort, "排序", Modifier.size(20.dp), tint = Muted) }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    listOf("最近阅读 / 导入", "书名", "阅读进度").forEachIndexed { i, name ->
                        DropdownMenuItem(text = { Text(name, fontSize = 13.sp) }, onClick = { sort = i; sortMenu = false },
                            trailingIcon = { if (sort == i) Icon(Icons.Outlined.Check, null, Modifier.size(16.dp)) })
                    }
                }
            }
            IconButton(onClick = { grid = !grid }, modifier = Modifier.size(34.dp)) {
                Icon(if (grid) Icons.Outlined.ViewList else Icons.Outlined.GridView, "切换书架布局", Modifier.size(20.dp), tint = Muted)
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
                    modifier = Modifier.size(36.dp).testTag("shelf_batch_transfer")) {
                    Icon(appIcon(AppIcon.UPLOAD), "上传或下载所选", Modifier.size(20.dp),
                        tint = if (selected.isNotEmpty() && !cloudBusy && onCloudBatch != null) Olive else Muted)
                }
                IconButton(enabled = selected.isNotEmpty() && onRemoveBatch != null,
                    onClick = { deletingBatch = selected },
                    modifier = Modifier.size(36.dp).testTag("shelf_batch_delete")) {
                    Icon(appIcon(AppIcon.TRASH), "删除所选", Modifier.size(20.dp),
                        tint = if (selected.isNotEmpty() && onRemoveBatch != null) Color(0xFFFF8B7B) else Muted)
                }
            }
        }
        if (displayed.isEmpty() && pendingImports.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                if (books.isEmpty()) EmptyLibrary(onImport)
                else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Outlined.SearchOff, null, Modifier.size(34.dp), tint = Muted)
                    Text("暂时没有匹配的书", color = Muted, modifier = Modifier.padding(top = 12.dp))
                }
            }
        } else if (grid) {
            LazyVerticalGrid(GridCells.Fixed(3), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                items(pendingImports, key = { "import-${it.id}" }) { PendingShelfBook(it, grid = true) }
                items(displayed, key = { it.id }) { book ->
                    val pending = transfer(book)
                    Column {
                        Box {
                            // 封面不再挂 ⋯ 与上传钮：单击阅读，长按弹操作面板。
                            BookCover(book, Modifier.fillMaxWidth().aspectRatio(.80f)
                                .combinedClickable(enabled = selectingBackup || !book.cloudOnly,
                                    onClick = { if (selectingBackup) selectBackup(book) else onOpen(book) },
                                    onLongClick = { if (!selectingBackup) sheetBook = book }),
                                null, pending != null, pending != null, pending?.stage.orEmpty(), pending?.fraction,
                                onCancelCloud?.let { { it(book) } }, pending?.cancellable == true, book.id in cloudDirtyBookIds)
                            if (selectingBackup) {
                                val picked = book.id in backupSelection
                                Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp)
                                    .background(if (picked) Olive else MaterialTheme.colorScheme.surface, CircleShape)
                                    .border(1.dp, if (picked) Olive else MaterialTheme.colorScheme.outlineVariant, CircleShape)
                                    .clickable { selectBackup(book) }.testTag("backup_select_${book.id}"),
                                    contentAlignment = Alignment.Center) {
                                    if (picked) Icon(Icons.Outlined.Check, "已选择《${book.title}》", Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onPrimary)
                                }
                            } else if (book.isDemo) Surface(Modifier.align(Alignment.TopStart).padding(6.dp), shape = appShape(5.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = .9f)) {
                                Text("示例", fontSize = 9.sp, color = Olive, modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp))
                            }
                        }
                        Text(book.title, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, maxLines = 2,
                            overflow = TextOverflow.Ellipsis, lineHeight = 19.sp,
                            modifier = Modifier.padding(top = 8.dp).testTag("shelf_book_title_${book.id}")
                                .combinedClickable(enabled = selectingBackup || !book.cloudOnly,
                                    onClick = { if (selectingBackup) selectBackup(book) else onOpen(book) },
                                    onLongClick = { if (!selectingBackup) sheetBook = book }))
                        if (book.author.isNotEmpty()) Text(book.author, fontSize = 11.sp, color = Muted,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.Bottom) {
                            Text("${(book.progress * 100).toInt()}%", fontSize = 10.5.sp, color = Olive, fontWeight = FontWeight.Medium)
                            Text(chapterLabel(book), fontSize = 10.5.sp, color = Muted, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp))
                        }
                    }
                }
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                items(pendingImports, key = { "import-${it.id}" }) { PendingShelfBook(it, grid = false) }
                items(displayed, key = { it.id }) { book ->
                    Column {
                        if (selectingBackup) Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(book.id in backupSelection, { selectBackup(book) },
                                modifier = Modifier.testTag("backup_select_${book.id}"))
                            Text(book.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        HistoryRow(book, { if (selectingBackup) selectBackup(book) else onOpen(book) }, onCloud?.let { { it(book) } }, cloudBusy || transfer(book) != null,
                            transfer(book) != null, transfer(book)?.stage.orEmpty(), transfer(book)?.fraction,
                            onCancelCloud?.let { { it(book) } }, transfer(book)?.cancellable == true, book.id in cloudDirtyBookIds)
                        Row(Modifier.fillMaxWidth().padding(start = 68.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("最新 · ${book.chapters.lastOrNull()?.title.orEmpty()}", modifier = Modifier.weight(1f),
                                color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            ShelfBookMenu(book, onDetails = { details = book }, onMove = { moving = book }, onDelete = { deleting = book },
                                onDeleteCloud = onDeleteCloud?.let { { deletingCloud = book } }, cloudBusy = cloudBusy || transfer(book) != null,
                                onClearAiSpeechCache = if (onClearAiSpeechCache != null || onClearSpeechWithCloud != null) { { clearingAiSpeech = book } } else null,
                                onGenerateSpeech = onGenerateSpeech?.let { { it(book.id) } },
                                onVoiceRoles = onVoiceRoles?.let { { it(book.id) } })
                        }
                    }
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
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(group.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${groupCounts[group.id] ?: 0} 本", color = Muted, fontSize = 11.sp)
                            }
                            IconButton(onClick = { editingGroup = group; groupName = group.name; groupEditor = true },
                                modifier = Modifier.testTag("shelf_group_rename_${group.id}")) {
                                Icon(Icons.Outlined.Edit, "重命名分组 ${group.name}", Modifier.size(20.dp))
                            }
                            IconButton(onClick = { deletingGroup = group }, modifier = Modifier.testTag("shelf_group_delete_${group.id}")) {
                                Icon(Icons.Outlined.DeleteOutline, "删除分组 ${group.name}", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.error)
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
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (book.author.isNotEmpty()) Text("作者：${book.author}")
                Text("格式：${book.format.name}${if (book.isDemo) " · 原创示例" else ""}")
                Text("目录：${book.chapters.size} 章")
                Text("总字数：" + when {
                    book.cloudOnly -> "下载后统计"
                    characterCount == null -> "统计中…"
                    characterCount!!.isFailure -> "统计失败"
                    else -> "${characterCount!!.getOrThrow()} 字"
                }, modifier = Modifier.testTag("book_character_count"))
                if (book.mode == LibraryMode.NOVEL) Text("AI 语音缓存：" + (speechCacheBytes?.let {
                    android.text.format.Formatter.formatShortFileSize(context, it)
                } ?: "统计中…"), modifier = Modifier.testTag("book_ai_speech_cache_size"))
                Text("分组：${groups.firstOrNull { it.id == book.groupId }?.name ?: "未分组"}")
                if (!book.isDemo) Text(if (book.cloudOnly) "存储：云端，尚未下载" else if (book.sourceLinked) "存储：引用原文件" else "存储：应用内保存")
                if (book.cloudBackupAt > 0) Text("云端备份：${SimpleDateFormat("yyyy.MM.dd HH:mm", Locale.CHINA).format(Date(book.cloudBackupAt))}")
                Text("进度：第 ${book.chapterIndex + 1} 章 · ${(book.progress * 100).toInt()}%")
                Text("最新章节：${book.chapters.lastOrNull()?.title.orEmpty()}")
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
                if (onRemoveWithCloud != null) onRemoveWithCloud(book, cloud) else onDelete(book)
                deleting = null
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
                    Row(Modifier.fillMaxWidth().clickable(enabled = cloudConfigured) { includeCloud = !includeCloud; allowMetered = false },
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

@Composable private fun PendingShelfBook(pending: PendingImport, grid: Boolean) {
    val fraction = pending.progress?.fraction?.coerceIn(0f, 1f)
    val stage = if (pending.queued) "等待导入" else pending.progress?.stage ?: "准备导入"
    val cover: @Composable () -> Unit = {
        Box((if (grid) Modifier.fillMaxWidth().aspectRatio(.83f) else Modifier.width(44.dp).height(66.dp))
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

@Composable private fun ShelfBookMenu(book: Book, modifier: Modifier = Modifier, onDetails: () -> Unit,
    onMove: () -> Unit, onDelete: () -> Unit, onDeleteCloud: (() -> Unit)? = null, cloudBusy: Boolean = false,
    onClearAiSpeechCache: (() -> Unit)? = null, onGenerateSpeech: (() -> Unit)? = null,
    onVoiceRoles: (() -> Unit)? = null) {
    var expanded by remember(book.id) { mutableStateOf(false) }
    Box(modifier) {
        IconButton(onClick = { expanded = true }, modifier = Modifier.size(26.dp).testTag("shelf_book_more_${book.id}")) {
            Icon(Icons.Outlined.MoreHoriz, "书籍信息", Modifier.size(18.dp), tint = Ink)
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text("书籍信息") }, onClick = { expanded = false; onDetails() })
            DropdownMenuItem(text = { Text("移动分组") }, onClick = { expanded = false; onMove() })
            if (book.hasSpeechText() && onGenerateSpeech != null) DropdownMenuItem(
                text = { Text("转化 AI 语音") }, onClick = { expanded = false; onGenerateSpeech() },
                modifier = Modifier.testTag("shelf_book_generate_speech_${book.id}"))
            if (book.mode == LibraryMode.NOVEL && onVoiceRoles != null) DropdownMenuItem(
                text = { Text("角色音色") }, onClick = { expanded = false; onVoiceRoles() },
                modifier = Modifier.testTag("shelf_book_voice_roles_${book.id}"))
            if (book.cloudEnabled && onDeleteCloud != null) DropdownMenuItem(
                text = { Text("删除云端文件", color = MaterialTheme.colorScheme.error) },
                onClick = { expanded = false; onDeleteCloud() }, enabled = !cloudBusy,
                modifier = Modifier.testTag("shelf_book_delete_cloud_${book.id}"))
            if (book.mode == LibraryMode.NOVEL && !book.cloudOnly && onClearAiSpeechCache != null) DropdownMenuItem(
                text = { Text("清理 AI 语音缓存") }, onClick = { expanded = false; onClearAiSpeechCache() },
                modifier = Modifier.testTag("shelf_book_clear_ai_speech_${book.id}"))
            DropdownMenuItem(text = { Text("移出书架", color = MaterialTheme.colorScheme.error) }, onClick = { expanded = false; onDelete() })
        }
    }
}

@Composable private fun ShelfMoveChoice(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (selected) Icon(Icons.Outlined.Check, "当前分组", Modifier.size(20.dp), tint = Olive)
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
        else BoxWithConstraints(Modifier.fillMaxSize()) {
            val cw = maxWidth.value
            val ch = maxHeight.value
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
            val chars = book.title.take(8).toList()
            val (typeSize, lineGap, startY) = verticalType(cw, ch, chars.size)
            Column(Modifier.offset(x = (cw * .62f - typeSize * .8f).dp, y = startY.dp)) {
                chars.forEach { ch0 ->
                    Box(Modifier.height(lineGap.dp).width((typeSize * 1.7f).dp), contentAlignment = Alignment.CenterStart) {
                        Text(ch0.toString(), fontSize = typeSize.sp, color = inkColor,
                            fontWeight = FontWeight.Medium, lineHeight = (typeSize * 1.1f).sp)
                    }
                }
            }
            if (book.author.isNotBlank()) Text(book.author, fontSize = (cw * .052f).coerceAtLeast(7f).sp,
                color = Color(0xFF6B6A66), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = (cw * .08f).dp, bottom = 10.dp).width((cw * .55f).dp))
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
                    .clickable(onClick = onCancelCloud).testTag("cloud_book_cancel_${book.id}"), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Close, "取消上传《${book.title}》", Modifier.size(14.dp), tint = Ink)
                }
            }
        }
        if (onCloud != null) {
            Surface(Modifier.align(Alignment.BottomEnd).padding(3.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = .92f), shape = CircleShape) {
                IconButton(onClick = onCloud, enabled = !cloudBusy, modifier = Modifier.size(32.dp).testTag("cloud_book_${book.id}")) {
                    val needsUpdate = book.cloudEnabled && !book.cloudOnly && cloudDirty
                    Icon(if (book.cloudOnly) appIcon(AppIcon.DOWNLOAD) else if (needsUpdate) appIcon(AppIcon.REFRESH)
                        else if (book.cloudEnabled) appIcon(AppIcon.CHECK) else appIcon(AppIcon.UPLOAD),
                        if (book.cloudOnly) "下载《${book.title}》" else if (needsUpdate) "更新《${book.title}》云端备份" else "备份《${book.title}》",
                        Modifier.size(19.dp).testTag(if (needsUpdate) "cloud_book_dirty_${book.id}" else if (book.cloudEnabled && !book.cloudOnly)
                            "cloud_book_synced_${book.id}" else "cloud_book_action_${book.id}"),
                        tint = if (book.cloudEnabled || book.cloudOnly) Olive else Muted)
                }
            }
        }
    }
}

@Composable fun EmptyLibrary(onImport: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(appShape(18.dp)).background(MaterialTheme.colorScheme.secondaryContainer).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(42.dp), tint = Olive)
        Text("暂无书籍", fontFamily = FontFamily.Serif, fontSize = 18.sp, modifier = Modifier.padding(top = 17.dp))
        Text("从本地导入小说、漫画或 PDF", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 9.dp))
        Button(onClick = onImport, modifier = Modifier.padding(top = 20.dp), shape = appShape(10.dp)) { Icon(Icons.Outlined.Add, null, Modifier.size(17.dp)); Text("导入第一本书", fontSize = 12.sp) }
    }
}

private fun chapterLabel(book: Book): String = book.chapters.getOrNull(book.chapterIndex)?.title ?: "尚未开始"
private fun relativeTime(time: Long): String {
    if (time == 0L) return "尚未阅读"
    val minutes = (System.currentTimeMillis() - time).coerceAtLeast(0) / 60000
    return when { minutes < 1 -> "刚刚"; minutes < 60 -> "${minutes} 分钟前"; minutes < 1440 -> "${minutes / 60} 小时前"; else -> "${minutes / 1440} 天前" }
}

/* ---------------- 长按操作面板 ---------------- */

private val SheetSky = Color(0xFF5FA8F0)
private val SheetAmber = Color(0xFFFFC24B)
private val SheetMint = Color(0xFF5FD0A0)
private val SheetViolet = Color(0xFFA78BFA)
private val SheetDanger = Color(0xFFD95B46)

private data class SheetAction(val icon: ImageVector, val title: String, val value: String = "", val onClick: () -> Unit)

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
            HorizontalDivider(Modifier.padding(top = 14.dp), color = Line)
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 12.dp)) {
                SheetQuick(Icons.Outlined.Info, "书籍信息", SheetSky, Modifier.weight(1f), onDetails)
                SheetQuick(Icons.Outlined.FolderOpen, "移动分组", SheetAmber, Modifier.weight(1f), onMove)
                onSpeech?.let { SheetQuick(Icons.Outlined.GraphicEq, "AI 语音", SheetMint, Modifier.weight(1f), it) }
                onRoles?.let { SheetQuick(Icons.Outlined.Mic, "角色音色", SheetViolet, Modifier.weight(1f), it) }
            }
            HorizontalDivider(color = Line)

            val rows = buildList {
                onCloud?.let {
                    add(SheetAction(Icons.Outlined.CloudUpload, if (book.cloudOnly) "下载到本机" else "备份到云端",
                        pending?.stage ?: if (book.cloudOnly) "" else if (cloudConfigured) "已连接" else "未配置", it))
                }
                onDeleteCloud?.let { add(SheetAction(Icons.Outlined.CloudOff, "删除云端文件", "", it)) }
                onClearCache?.let { add(SheetAction(Icons.Outlined.AutoAwesome, "清理 AI 语音缓存", "", it)) }
            }
            if (rows.isNotEmpty()) {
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
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)
                .clip(appShape(14.dp)).background(Color(0xFFFFF2F0)).clickable(onClick = onDelete)
                .padding(horizontal = 14.dp, vertical = 15.dp).testTag("sheet_remove_book"),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(20.dp), tint = SheetDanger)
                Text("移出书架", color = SheetDanger, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(start = 12.dp))
            }
        }
    }
}

@Composable private fun SheetQuick(icon: ImageVector, label: String, color: Color, modifier: Modifier = Modifier,
    onClick: () -> Unit) {
    Column(modifier.clip(appShape(12.dp)).clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(44.dp).background(color, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(22.dp), tint = Color.White)
        }
        Text(label, fontSize = 11.5.sp, maxLines = 1, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable private fun SheetRow(action: SheetAction) {
    Row(Modifier.fillMaxWidth().clickable(onClick = action.onClick)
        .padding(start = 14.dp, end = 12.dp, top = 15.dp, bottom = 15.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(action.icon, null, Modifier.size(20.dp), tint = Muted)
        Text(action.title, Modifier.weight(1f).padding(start = 12.dp), fontSize = 13.5.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (action.value.isNotEmpty()) Text(action.value, fontSize = 11.5.sp, color = Muted,
            modifier = Modifier.padding(end = 4.dp))
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(16.dp), tint = Muted)
    }
}
