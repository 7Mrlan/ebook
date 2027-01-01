package com.eyue.reader.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.*
import com.eyue.reader.data.cloud.DEFAULT_WEBDAV_SERVER
import com.eyue.reader.data.cloud.normalizeWebDavServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

private enum class SettingsPage(val title: String, val subtitle: String) {
    SPEECH("朗读引擎", "系统语音与 AI 语音"),
    CLOUD("WebDAV 备份与还原", "连接、备份与恢复"),
    CACHE("清理缓存", "释放本机空间"),
    FEEDBACK("问题反馈", "告诉我们哪里不对"),
    ABOUT("关于", "版本与许可"),
    PRIVACY("隐私政策", "数据如何被使用"),
    TERMS("用户协议", "使用洛书的约定"),
    OPEN_SOURCE("开源相关", "上游项目与许可证"),
    CHANGELOG("更新日志", "每个版本改了什么")
}

@Suppress("UNUSED_PARAMETER")
@Composable fun SettingsScreen(state: LibraryState, onSettings: (ReaderSettings) -> Unit,
    onChapterRule: (String) -> Unit, onImportFont: () -> Unit, onClearHistory: () -> Unit,
    cloudAccount: String = "", cloudServerUrl: String = DEFAULT_WEBDAV_SERVER,
    cloudConfigured: Boolean = false, cloudBusy: Boolean = false, cloudTaskLabel: String = "",
    cloudFraction: Float? = null, onSaveCloudAccount: (String, String, String) -> Unit = { _, _, _ -> },
    onTestCloudConnection: () -> Unit = {}, onCloudAutoBackup: (Boolean) -> Unit = {},
    onRestoreCloudBookInfo: () -> Unit = {}, onDisconnectCloud: () -> Unit = {},
    onCloudAutoBackupMetered: (Boolean) -> Unit = {}, aiSpeechConfig: AiSpeechConfig? = null,
    onSpeechEngine: (SpeechEngine) -> Unit = {}, onSaveAiSpeech: (String, String, String, String, String) -> Unit = { _, _, _, _, _ -> },
    aiSpeechProfiles: List<AiSpeechConfig> = emptyList(), onSelectAiSpeechProfile: (String) -> Unit = {},
    onSaveAiSpeechProfile: ((AiSpeechConfig) -> Unit)? = null,
    onTestAiSpeechConnection: (suspend (AiSpeechConfig) -> String)? = null,
    onThemeMode: (ThemeMode) -> Unit = {}, onClearAiSpeechCaches: () -> Unit = {},
    onTestCloudDraftConnection: (suspend (account: String, password: String, server: String) -> String)? = null,
    onAiSpeechFallback: (Boolean) -> Unit = {}, onBookVoiceRoles: (String) -> Unit = {},
    onCleanup: ((LibraryCleanupKind, Boolean) -> Unit)? = null, speechCacheRevision: Int = 0,
    meteredNetwork: Boolean = false, onCommonVoiceRoles: () -> Unit = {},
    onEinkMode: (Boolean) -> Unit = {}, onTabletDualPage: (Boolean) -> Unit = {},
    onIconAppearance: (IconAppearance) -> Unit = {},
    onNavigate: () -> Unit = {}) {
    // Restore the navigation stack across tab disposal, but leave transient dialogs unsaved.
    var pages by rememberSaveable(stateSaver = listSaver<List<SettingsPage>, String>(
        save = { stack -> stack.map { it.name } },
        restore = { names -> names.mapNotNull { name -> SettingsPage.entries.find { it.name == name } } }
    )) { mutableStateOf(emptyList<SettingsPage>()) }
    var direction by remember { mutableIntStateOf(1) }
    var cleanup by remember { mutableStateOf<LibraryCleanupKind?>(null) }
    val page = pages.lastOrNull()
    val pageStates = rememberSaveableStateHolder()
    val context = LocalContext.current
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    val cleanupUsage by produceState<Result<LibraryCleanupUsage>?>(null, state, speechCacheRevision, page == SettingsPage.CACHE) {
        value = if (page != SettingsPage.CACHE) null else try {
            Result.success(withContext(Dispatchers.IO) { measureLibraryCleanup(context, state) })
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { Result.failure(failure) }
    }
    fun open(value: SettingsPage) { onNavigate(); direction = 1; pages = pages + value }
    fun back() { onNavigate(); direction = -1; pages = pages.dropLast(1) }
    BackHandler(enabled = page != null, onBack = ::back)
    Column(Modifier.fillMaxSize().testTag("settings_screen")) {
        SettingsHeader(page, onBack = ::back)
        // Each destination owns its scroll anchor. Reusing the home offset can hide
        // the first actions on a shorter child page after adding appearance choices.
        // 子页进场是「同一处内容换了一页」，不是整页被推走：时长与曲线取 panelSwapInOffset /
        // panelSwapOutOffset（027 第 2j 节），不再按屏宽算百分比——大屏上 width/10 有几十 dp，
        // 读起来像抽屉侧滑。位移量借用 OverlayEnterOffsetDp 那个 8dp：它原本描述居中弹层起点
        // 下移 8dp，这里只取同一数值当水平微移量，与弹层进场无关。
        // 减弱动效 / 墨水屏下这一段退化为 snap：不位移、不淡入，直接换页。
        val pageSwap = if (motion) {
            val forward = direction >= 0
            val offset = with(LocalDensity.current) { MotionTokens.OverlayEnterOffsetDp.dp.roundToPx() }
            val enter = slideInHorizontally(MotionTokens.panelSwapInOffset) { _ -> if (forward) offset else -offset } +
                fadeIn(MotionTokens.panelSwapIn)
            val exit = slideOutHorizontally(MotionTokens.panelSwapOutOffset) { _ -> if (forward) -offset else offset } +
                fadeOut(MotionTokens.panelSwapOut)
            ContentTransform(enter, exit, 0f, null)
        } else ContentTransform(fadeIn(snap()), fadeOut(snap()), 0f, null)
        // 页面内容自己占满可用高度；togetherWith 默认带 SizeTransform，会把两页的高度差也做成
        // 动画、每帧重排整个设置页。这里只让位移与透明度承担过渡，所以两个分支都直接构造
        // ContentTransform 并把 sizeTransform 传 null（1.12 起 sizeTransform 属性是 internal，
        // 不能再 apply { sizeTransform = null }）。
        val pageTransition = pageSwap
        AnimatedContent(targetState = page, modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = { pageTransition }, label = "settings_page") { target ->
            pageStates.SaveableStateProvider(target?.name ?: "settings_home") {
                SettingsPageContent {
                    when (target) {
                        null -> {
                            HomeSettings(state, onThemeMode, onEinkMode, onTabletDualPage,
                                onIconAppearance, ::open, cloudConfigured)
                        }
                        SettingsPage.SPEECH -> {
                            SettingsCard { SpeechEngineSettings(state.speechEngine, aiSpeechConfig, onSpeechEngine, onSaveAiSpeech,
                                profiles = aiSpeechProfiles, onSelectProfile = onSelectAiSpeechProfile, onSaveProfile = onSaveAiSpeechProfile,
                                onTestConnection = onTestAiSpeechConnection,
                                fallbackEnabled = state.aiSpeechFallback, onFallbackEnabled = onAiSpeechFallback) }
                            SettingsCard {
                                SettingsLink(KubaiIcon.USERS, "通用角色", "${state.commonVoiceRoles.size} 个角色",
                                    "settings_common_voice_roles", onClick = onCommonVoiceRoles)
                            }
                            SettingsCard {
                                Text("各书角色音色", Modifier.padding(start = 16.dp, top = 14.dp, bottom = 2.dp),
                                    fontSize = 12.sp, color = Muted, fontWeight = FontWeight.Medium)
                                val books = state.books.filter { it.mode == LibraryMode.NOVEL && it.voiceRoles.isNotEmpty() }
                                books.forEachIndexed { index, book ->
                                    if (index > 0) SettingsSeparator()
                                    SettingsLink(KubaiIcon.USERS, book.title, "${book.voiceRoles.size} 个角色",
                                        "settings_book_roles_${book.id}", onClick = { onBookVoiceRoles(book.id) })
                                }
                                if (books.isEmpty()) Text("暂无角色信息", Modifier.padding(16.dp),
                                    fontSize = 12.sp, color = Muted)
                            }
                        }
                        SettingsPage.CLOUD -> CloudBackupSettings(cloudAccount, cloudConfigured, state.cloudAutoBackup, cloudBusy,
                            cloudTaskLabel, cloudFraction, onSaveCloudAccount, onTestCloudConnection, onCloudAutoBackup,
                            onRestoreCloudBookInfo, onDisconnectCloud, cloudServerUrl, state.cloudAutoBackupMetered,
                            onCloudAutoBackupMetered, onTestCloudDraftConnection)
                        SettingsPage.CACHE -> SettingsCard {
                            LibraryCleanupKind.entries.forEachIndexed { index, kind ->
                                if (index > 0) SettingsSeparator()
                                SettingsLink(when (kind) {
                                    LibraryCleanupKind.HISTORY -> KubaiIcon.HISTORY
                                    LibraryCleanupKind.AI_AUDIO -> KubaiIcon.HEADPHONES
                                    LibraryCleanupKind.ANNOTATIONS -> KubaiIcon.STICKY_NOTE
                                    LibraryCleanupKind.ROLES -> KubaiIcon.USERS
                                }, cleanupTitle(kind), when {
                                    cleanupUsage == null -> "统计中…"
                                    cleanupUsage!!.isFailure -> "统计失败"
                                    else -> android.text.format.Formatter.formatShortFileSize(context, cleanupUsage!!.getOrThrow().bytes(kind))
                                }, cleanupTag(kind), onClick = { cleanup = kind })
                            }
                        }
                        SettingsPage.ABOUT -> {
                            SettingsCard { AboutIntro(onOpenChangelog = { open(SettingsPage.CHANGELOG) }) }
                            SettingsCard {
                                listOf(SettingsPage.PRIVACY, SettingsPage.TERMS, SettingsPage.OPEN_SOURCE)
                                    .forEachIndexed { index, destination ->
                                        if (index > 0) SettingsSeparator()
                                        SettingsLink(
                                            when (destination) {
                                                SettingsPage.PRIVACY -> KubaiIcon.SHIELD
                                                SettingsPage.TERMS -> KubaiIcon.FILE_TEXT
                                                else -> KubaiIcon.FILE_CODE
                                            },
                                            destination.title, "", "settings_about_${destination.name.lowercase()}"
                                        ) { open(destination) }
                                    }
                            }
                        }
                        SettingsPage.FEEDBACK -> SettingsCard { PageTextCard { FeedbackContent() } }
                        SettingsPage.PRIVACY -> SettingsCard { PageTextCard { LegalDocumentContent("privacy") } }
                        SettingsPage.TERMS -> SettingsCard { PageTextCard { LegalDocumentContent("terms") } }
                        SettingsPage.OPEN_SOURCE -> SettingsCard { PageTextCard { OpenSourceContent() } }
                        SettingsPage.CHANGELOG -> SettingsCard { PageTextCard { CurrentChangelogContent() } }
                    }
                }
            }
        }
    }
    cleanup?.let { kind ->
        CleanupDialog(cleanupTitle(kind) + "？", when (kind) {
            LibraryCleanupKind.HISTORY -> "阅读首页的历史记录将清空。书架、阅读进度和书签笔记继续保留。"
            LibraryCleanupKind.AI_AUDIO -> "删除所有书籍已生成的 AI 音频，下次朗读时重新生成。书籍、阅读进度和标注保留。"
            LibraryCleanupKind.ANNOTATIONS -> "清空全部书籍的笔记、彩色标记和划线，保留书签及阅读进度。"
            LibraryCleanupKind.ROLES -> "清空通用及全部书籍的角色名字、音色、描述及场景资料。"
        }, cleanupUsage?.getOrNull()?.bytes(kind), cloudConfigured && onCleanup != null, meteredNetwork,
            if (kind == LibraryCleanupKind.AI_AUDIO) "云端 AI 音频占用：0 B。AI 音频仅保存在本机，勾选也不会删除云端书籍或阅读记录。"
            else "勾选后同步清空云端备份中的对应记录，保留云端书籍文件。", onConfirm = { cloud ->
                if (onCleanup != null) onCleanup(kind, cloud)
                else when (kind) {
                    LibraryCleanupKind.HISTORY -> onClearHistory()
                    LibraryCleanupKind.AI_AUDIO -> onClearAiSpeechCaches()
                    else -> Unit
                }
                cleanup = null
            }, onDismiss = { cleanup = null }, tag = cleanupTag(kind),
            confirmLabel = if (kind == LibraryCleanupKind.AI_AUDIO) "清理" else "清空", sizeError = cleanupUsage?.isFailure == true)
    }
}

@Composable private fun SettingsHeader(page: SettingsPage?, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 8.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (page != null) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back")) {
                SwordArrow(SwordDirection.Left, contentDescription = "返回")
            }
        } else Spacer(Modifier.width(12.dp))
        AnimatedContent(targetState = page, transitionSpec = {
            fadeIn(tween(180, easing = MotionTokens.EaseOutExpo)) togetherWith fadeOut(tween(120))
        }, label = "settings_header") { target ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(target?.title ?: "设置", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text(target?.subtitle ?: "外观、阅读与数据", fontSize = 11.5.sp, color = Muted)
            }
        }
    }
}

@Composable private fun HomeSettings(state: LibraryState, onThemeMode: (ThemeMode) -> Unit,
    onEinkMode: (Boolean) -> Unit, onTabletDualPage: (Boolean) -> Unit,
    onIconAppearance: (IconAppearance) -> Unit,
    open: (SettingsPage) -> Unit, cloudConfigured: Boolean) {
    SettingsSectionLabel("外观")
    SettingsCard {
        SettingsRow {
            Text("夜间模式", Modifier.weight(1f), fontSize = 14.sp)
            NightModeSegment(state.themeMode, onThemeMode)
        }
    }
    SettingsCard { IconColorSettings(state.iconAppearance, onIconAppearance, "settings_icon_color") }
    SettingsSectionLabel("阅读")
    SettingsCard {
        SettingsToggle("墨水屏模式", "高对比度显示，关闭翻页动画", state.einkMode, onEinkMode,
            "settings_eink_mode", KubaiIcon.MONITOR)
        SettingsSeparator()
        SettingsToggle("平板横屏双页", "宽屏横向翻页时并排显示两页", state.tabletDualPage, onTabletDualPage,
            "settings_tablet_dual_page", KubaiIcon.TABLET)
        SettingsSeparator()
        SettingsLink(KubaiIcon.HEADPHONES, "朗读引擎",
            if (state.speechEngine == SpeechEngine.AI) "AI 语音" else "系统语音",
            "settings_speech", onClick = { open(SettingsPage.SPEECH) })
    }
    SettingsSectionLabel("数据")
    SettingsCard {
        SettingsLink(KubaiIcon.CLOUD, "WebDAV 备份与还原",
            if (cloudConfigured) "已连接" else "未配置", "settings_cloud", onClick = { open(SettingsPage.CLOUD) })
        SettingsSeparator()
        SettingsLink(KubaiIcon.ERASER, "清理缓存", "", "settings_cache", onClick = { open(SettingsPage.CACHE) })
    }
    SettingsSectionLabel("其他")
    SettingsCard {
        SettingsLink(KubaiIcon.MESSAGE, "问题反馈", "", "settings_feedback", onClick = { open(SettingsPage.FEEDBACK) })
        SettingsSeparator()
        SettingsLink(KubaiIcon.INFO, "关于", "", "settings_about", onClick = { open(SettingsPage.ABOUT) })
    }
}

@Composable private fun SettingsPageContent(content: @Composable ColumnScope.() -> Unit) {
    val scrollState = rememberScrollState()
    // 滚动条改成叠在内容右缘的拇指（032）：不占布局宽度，
    // 内容自己那 16dp 的右内边距正好让出拇指的命中区。
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(scrollState).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        AppScrollThumb(state = scrollState, modifier = Modifier.align(Alignment.CenterEnd))
    }
}

@Composable private fun SettingsSectionLabel(text: String) {
    Text(text, Modifier.padding(start = 6.dp, top = 6.dp), fontSize = 12.sp,
        fontWeight = FontWeight.Medium, color = Muted)
}

/** 设置页的卡片也是玻璃面：浅色纸上靠投影、上缘光与发丝边读出厚度，而不是整块浅蓝。 */
@Composable private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().liquidGlass(20.dp), content = content)
}

@Composable private fun SettingsSeparator() = HorizontalDivider(
    color = Line.copy(alpha = .75f),
    modifier = Modifier.padding(horizontal = 16.dp)
)

/**
 * 行首图标：方片底与图标都用该图标自己的主色（与 icons.kubai.design 的 mixed 模式一致），
 * 所以一排图标是有色的，但饱和度压在底片里，不会抢标题。
 */
@Composable private fun SettingTag(icon: KubaiIcon, interaction: MutableInteractionSource? = null) {
    val dark = LocalAppDarkTheme.current
    // 方片底跟图标当前配色走（混合/单色/自定义），不只取图标自带色。
    val accent = kubaiAccent(icon, null)
    Box(Modifier.size(32.dp).background(accent.copy(alpha = if (dark) .20f else .12f), appShape(10.dp)),
        contentAlignment = Alignment.Center) {
        KubaiGlyphIcon(icon, modifier = Modifier.size(19.dp), interaction = interaction)
    }
}

@Composable private fun SettingsRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable private fun SettingsToggle(title: String, summary: String, checked: Boolean, onChecked: (Boolean) -> Unit,
    tag: String, icon: KubaiIcon) {
    // 开关本身是点击目标，行不额外可点；图标跟随开关的按压做动作。
    val interaction = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        SettingTag(icon, interaction)
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 14.sp)
            Text(summary, color = Muted, fontSize = 12.sp, lineHeight = 18.sp)
        }
        Switch(checked, onChecked, interactionSource = interaction, modifier = Modifier.testTag(tag))
    }
}

/** 禁用行的整体透明度：沿用 Material 的 38%，整行同一种降权，不按元素分别调色。 */
private const val SettingsDisabledAlpha = .38f

@Composable private fun SettingsLink(icon: KubaiIcon, title: String, value: String, tag: String,
    enabled: Boolean = true, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    // 整行共用一个 interaction：点在行内任何位置，图标都会在抬手后做自己的动作。
    val interaction = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth()
        .clickable(enabled = enabled, interactionSource = interaction, indication = LocalIndication.current, onClick = onClick)
        .testTag(tag)
        // 禁用是整行的状态：图标、标题、行尾值、chevron 一起退到 38%（图标没了自己的色相），
        // 并显式报 disabled 语义——只把标题变淡会读成「还能点」。
        .alpha(if (enabled) 1f else SettingsDisabledAlpha)
        .semantics { if (!enabled) disabled() }
        .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        SettingTag(icon, interaction)
        Text(title, Modifier.weight(1f).padding(start = 12.dp), fontSize = 14.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (value.isNotBlank()) Text(value, Modifier.widthIn(max = 110.dp).padding(start = 8.dp), color = Muted, fontSize = 12.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        // 需要行尾挂别的动作时用 trailing 顶掉 chevron，别把第二个按钮塞进行里。
        if (trailing != null) trailing() else RowChevron(Muted.copy(alpha = .8f), Modifier.padding(start = 8.dp))
    }
}

@Composable private fun PageTextCard(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp), content = content)
}

/**
 * 夜间模式三段：浅色 / 深色 / 系统。
 * 选中块是一枚会滑动的小玻璃（模式 g），主题切换时它从旧项滑到新项，与玻璃换色同时发生。
 */
@Composable private fun NightModeSegment(value: ThemeMode, onChange: (ThemeMode) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val glass = rememberGlassStyle()
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    val options = listOf(ThemeMode.LIGHT to "浅色", ThemeMode.DARK to "深色", ThemeMode.SYSTEM to "系统")
    val index = options.indexOfFirst { it.first == value }.coerceAtLeast(0)
    val slot by animateFloatAsState(index.toFloat(), if (motion) MotionTokens.pill else snap(), label = "theme_segment")
    val pillW = with(LocalDensity.current) { ((168 - 6) / 3f).dp.toPx() }
    val padPx = with(LocalDensity.current) { 3.dp.toPx() }
    Row(Modifier.width(168.dp).height(32.dp).clip(RoundedCornerShape(10.dp))
        // 顺序要紧：背景先画，选中块后画，否则 background 会盖住 drawBehind 里的胶囊。
        .background(colors.primaryContainer.copy(alpha = .58f))
        .drawBehind {
            val left = padPx + slot * pillW
            drawRoundRect(colors.surface.copy(alpha = .97f), topLeft = Offset(left, padPx),
                size = Size(pillW, size.height - padPx * 2f), cornerRadius = CornerRadius(8.dp.toPx()))
            drawRoundRect(glass.highlightRim, topLeft = Offset(left, padPx),
                size = Size(pillW, size.height - padPx * 2f), cornerRadius = CornerRadius(8.dp.toPx()),
                style = Stroke(1.dp.toPx()))
        }
        .padding(3.dp).selectableGroup()) {
        options.forEach { (mode, label) ->
            val on = value == mode
            val ink by animateColorAsState(if (on) colors.primary else colors.onSurfaceVariant,
                tween(220, easing = MotionTokens.EaseInOut), label = "theme_segment_ink")
            // 关掉 Material 涟漪：它在整格上画一块方形灰罩（截图里那个灰框就是这个），
            // 改为在格子自己的 8dp 圆角里做极淡的主色按压。
            val interaction = rememberPressInteraction()
            Box(Modifier.weight(1f).fillMaxHeight()
                .pressTint(interaction, 8.dp)
                .selectable(on, interactionSource = interaction, indication = null,
                    role = Role.RadioButton, onClick = { onChange(mode) })
                .testTag("settings_theme_${mode.name.lowercase()}"), contentAlignment = Alignment.Center) {
                Text(label, fontSize = 12.sp, maxLines = 1, color = ink,
                    fontWeight = if (on) FontWeight.Medium else FontWeight.Normal)
            }
        }
    }
}

private fun cleanupTitle(kind: LibraryCleanupKind) = when (kind) {
    LibraryCleanupKind.HISTORY -> "清空阅读历史"
    LibraryCleanupKind.AI_AUDIO -> "清理 AI 语音缓存"
    LibraryCleanupKind.ANNOTATIONS -> "清空阅读笔记"
    LibraryCleanupKind.ROLES -> "清空角色信息"
}

private fun cleanupTag(kind: LibraryCleanupKind) = "settings_clear_" + when (kind) {
    LibraryCleanupKind.HISTORY -> "history"; LibraryCleanupKind.AI_AUDIO -> "ai_speech"
    LibraryCleanupKind.ANNOTATIONS -> "annotations"; LibraryCleanupKind.ROLES -> "roles"
}

@Composable internal fun CloudBackupSettings(account: String, configured: Boolean, autoBackup: Boolean, busy: Boolean,
    taskLabel: String, fraction: Float?, onSave: (String, String, String) -> Unit, onTest: () -> Unit,
    onAutoBackup: (Boolean) -> Unit, onRestore: () -> Unit, onDisconnect: () -> Unit,
    serverUrl: String = DEFAULT_WEBDAV_SERVER, autoBackupMetered: Boolean = false,
    onAutoBackupMetered: (Boolean) -> Unit = {},
    onTestDraftConnection: (suspend (account: String, password: String, server: String) -> String)? = null) {
    var accountDialog by remember { mutableStateOf(false) }
    var disconnectConfirm by remember { mutableStateOf(false) }
    val moreButton: (@Composable () -> Unit)? = if (configured) {
        { CloudAccountMore(enabled = !busy, onDisconnect = { disconnectConfirm = true }) }
    } else null
    // 033「Nothing is removed」：原按钮上的账号留在行尾；value 有宽度上限，长账号会截断。
    val status = when {
        !configured -> "未配置"
        account.isBlank() -> "已连接"
        else -> "已连接 · $account"
    }
    SettingsCard {
        Column(Modifier.fillMaxWidth().testTag("cloud_settings")) {
            // 033：网盘配置降成一行导航，连接状态写在行尾——它不再是和还原并排的同级大按钮。
            // 解绑是不可撤销的破坏性动作，收进这一行的更多菜单里，且仍然先确认。
            SettingsLink(KubaiIcon.CLOUD, "网盘配置", status,
                "cloud_open_account", enabled = !busy, trailing = moreButton) { accountDialog = true }
            SettingsSeparator()
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (busy) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(17.dp), color = Olive, strokeWidth = 2.dp)
                    Text(taskLabel, fontSize = 12.sp, modifier = Modifier.weight(1f).padding(start = 8.dp))
                    fraction?.let { Text("${(it.coerceIn(0f, 1f) * 100).toInt()}%", fontSize = 12.sp) }
                }
                CloudPreferenceToggle("自动备份", "仅更新已手动上传的书籍及其记录", autoBackup, configured && !busy,
                    "cloud_auto_backup", onAutoBackup)
                CloudPreferenceToggle("允许计费网络自动备份", "可能使用移动数据", autoBackupMetered, configured && !busy,
                    "cloud_auto_backup_metered", onAutoBackupMetered)
                HorizontalDivider(color = Line)
                // 说明先于按钮：读清楚会发生什么，再按下整张卡唯一的主操作。
                Text("先还原书架、分组及阅读记录，再点击书籍云图标下载正文。", style = MaterialTheme.typography.bodySmall, color = Muted)
                Button(onClick = onRestore, enabled = configured && !busy,
                    modifier = Modifier.fillMaxWidth().testTag("cloud_restore_info")) {
                    Text("手动还原书籍信息")
                }
            }
        }
    }
    if (disconnectConfirm) AlertDialog(onDismissRequest = { disconnectConfirm = false },
        modifier = Modifier.testTag("cloud_disconnect_dialog"),
        title = { Text("解绑此账号？") },
        text = { Text("本机将清除网盘账号与密码，并关闭自动备份；云端已有的备份保留。") },
        confirmButton = {
            TextButton(onClick = { disconnectConfirm = false; onDisconnect() },
                modifier = Modifier.testTag("cloud_disconnect_confirm")) { Text("解绑", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { disconnectConfirm = false }) { Text("取消") } })
    if (accountDialog) CloudAccountDialog(account, serverUrl, configured, busy, onSave, onTestDraftConnection, onTest) { accountDialog = false }
}

/** 账号行尾的更多菜单：一行里只放一个低频破坏性动作，免得解绑和还原抢同一层；忙碌时禁用。 */
@Composable private fun CloudAccountMore(enabled: Boolean, onDisconnect: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Box(Modifier.size(36.dp).clip(appShape(10.dp)).clickable(enabled = enabled, onClick = { expanded = true })
            .testTag("cloud_account_more").semantics { contentDescription = "账号操作" },
            contentAlignment = Alignment.Center) {
            KubaiGlyphIcon(KubaiIcon.MORE, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded, { expanded = false }) {
            DropdownMenuItem(text = { Text("解绑此账号", color = MaterialTheme.colorScheme.error) },
                onClick = { expanded = false; onDisconnect() },
                modifier = Modifier.testTag("cloud_disconnect"))
        }
    }
}

@Composable private fun CloudPreferenceToggle(title: String, detail: String, checked: Boolean, enabled: Boolean, tag: String,
    onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        Switch(checked, onChange, enabled = enabled, modifier = Modifier.testTag(tag))
    }
}

@Composable private fun CloudAccountDialog(account: String, serverUrl: String, configured: Boolean, busy: Boolean,
    onSave: (String, String, String) -> Unit,
    onTestDraft: (suspend (String, String, String) -> String)?, onTestSaved: () -> Unit, onDismiss: () -> Unit) {
    var accountDraft by remember(account) { mutableStateOf(account) }
    var serverDraft by remember(serverUrl) { mutableStateOf(serverUrl) }
    var passwordDraft by remember(account, serverUrl, configured) { mutableStateOf("") }
    var testJob by remember { mutableStateOf<Job?>(null) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testFailed by remember { mutableStateOf(false) }
    var generation by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val normalized = remember(serverDraft) { runCatching { normalizeWebDavServer(serverDraft) } }
    val error = normalized.exceptionOrNull()?.message
    val sameAccount = configured && accountDraft.trim() == account && normalized.getOrNull() == serverUrl
    val valid = error == null && accountDraft.isNotBlank() && (passwordDraft.isNotBlank() || sameAccount)
    fun invalidateTest() { generation++; testJob?.cancel(); testJob = null; testing = false; testResult = null }
    fun close() { invalidateTest(); onDismiss() }
    DisposableEffect(Unit) { onDispose { testJob?.cancel() } }
    AlertDialog(onDismissRequest = ::close, modifier = Modifier.testTag("cloud_account_dialog"), title = { Text("网盘配置") }, text = {
        Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(serverDraft, { invalidateTest(); serverDraft = it }, label = { Text("WebDAV 服务器") },
                modifier = Modifier.fillMaxWidth().testTag("cloud_server"), enabled = !busy, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), isError = error != null,
                supportingText = { Text(error ?: if (normalized.getOrNull()?.startsWith("http:") == true)
                    "HTTP 会明文传输账号密码，建议使用 HTTPS" else "填写完整 WebDAV 路径，备份保存在其 ERead 子目录") })
            OutlinedTextField(accountDraft, { invalidateTest(); accountDraft = it }, label = { Text("账号") },
                modifier = Modifier.fillMaxWidth().testTag("cloud_account"), enabled = !busy, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
            OutlinedTextField(passwordDraft, { invalidateTest(); passwordDraft = it }, label = { Text("密码 / 应用密码") },
                modifier = Modifier.fillMaxWidth().testTag("cloud_password"), enabled = !busy, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                supportingText = { Text(if (sameAccount) "留空可沿用已保存的密码" else "坚果云需使用第三方应用密码；更换账号或服务器时重新填写") })
            OutlinedButton(enabled = valid && !busy && !testing && (onTestDraft != null || sameAccount),
                modifier = Modifier.fillMaxWidth().testTag("cloud_test_connection"), onClick = {
                    invalidateTest()
                    if (onTestDraft == null) onTestSaved() else {
                        val token = generation
                        val draftAccount = accountDraft.trim(); val draftPassword = passwordDraft; val draftServer = normalized.getOrThrow()
                        testing = true
                        testJob = scope.launch {
                            try {
                                val message = onTestDraft(draftAccount, draftPassword, draftServer)
                                if (generation == token) { testResult = message; testFailed = false }
                            } catch (cancelled: CancellationException) { throw cancelled }
                              catch (failure: Exception) { if (generation == token) { testResult = failure.message ?: "测试连接失败"; testFailed = true } }
                            finally { if (generation == token) { testing = false; testJob = null } }
                        }
                    }
                }) { Text(if (testing) "正在测试…" else "测试连接") }
            if (testing) TextButton(onClick = ::invalidateTest, modifier = Modifier.testTag("cloud_cancel_test")) { Text("取消测试") }
            testResult?.let { Text(it, modifier = Modifier.testTag("cloud_test_result"),
                color = if (testFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodySmall) }
        }
    }, confirmButton = { TextButton(onClick = {
        invalidateTest(); onSave(accountDraft.trim(), passwordDraft, normalized.getOrThrow()); passwordDraft = ""
    }, enabled = !busy && !testing && valid, modifier = Modifier.testTag("cloud_save_account")) { Text("保存账号") } },
        dismissButton = { TextButton(onClick = ::close) { Text("关闭") } })
}
