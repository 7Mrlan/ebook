package com.eyue.reader.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FormatColorFill
import androidx.compose.material.icons.outlined.FormatUnderlined
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.StickyNote2
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.UnderlineStyle
import kotlinx.coroutines.launch

/**
 * What the selection sheet is currently doing. 标记 and 划线 each own a second step so the colour
 * palette and the underline style are reachable in one tap, instead of only existing inside the
 * note dialog.
 */
internal enum class ReaderSelectionStep { ACTIONS, MARK_COLORS }

internal data class ReaderSelectionRequest(
    val text: String,
    val quote: String?,
    val rect: Rect?,
    /** False while the anchor is still being resolved; editing/saving must wait for it. */
    val anchorReady: Boolean,
)

/** One tappable action in the sheet's action row. */
private data class ReaderSheetAction(
    val id: String,
    val label: String,
    val icon: KubaiIcon,
    val accent: Color? = null,
    val onClick: () -> Unit,
)

/**
 * The reader's own selection sheet: a dark floating capsule that springs in from the selected
 * line, with an icon + label per action. It replaces Chromium's stock toolbar (see ReaderWebView)
 * so the surface can follow the reader theme and host the colour palette and underline style.
 *
 * Motion is deliberate rather than decorative: the sheet scales up from the tail, actions stagger
 * in left to right, and switching steps cross-fades horizontally so the sheet never jumps size.
 */
@Composable
internal fun ReaderSelectionSheet(
    request: ReaderSelectionRequest,
    onDismiss: () -> Unit,
    onNote: () -> Unit,
    onMark: (Long) -> Unit,
    onUnderline: (UnderlineStyle, Long) -> Unit,
    onCopy: () -> Unit,
    onEdit: (() -> Unit)?,
    onRole: (() -> Unit)?,
    dismissOnClickOutside: Boolean = true,
) {
    val size = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val fallback = Rect(size.width / 2f, size.height / 2f, size.width / 2f + 1, size.height / 2f + 1)
    val anchor = request.rect ?: fallback
    var step by remember(request.text, request.rect) { mutableStateOf(ReaderSelectionStep.ACTIONS) }
    var color by remember { mutableStateOf(ReaderMarkColors.first().second) }
    // 划线 commits immediately with this style; the annotations panel changes it afterwards.
    val style = UnderlineStyle.STRAIGHT
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current

    // 选区工具条的三段动效一律取自 MotionTokens（027 弹性入场的归口）：整体 selectionIn、内层
    // 按钮 selectionItem + SelectionStaggerMs 级联、离场 selectionOut；减弱动效 / 墨水屏由
    // reducedOr 退化成 snap，不缩放、不位移、不级联。
    val enterSpec = reducedOr(MotionTokens.selectionIn, motion)
    val itemSpec = reducedOr(MotionTokens.selectionItem, motion)
    val exitSpec = reducedOr(MotionTokens.selectionOut, motion)
    val swapSpec = reducedOr(MotionTokens.panelSwapIn, motion)

    // 引文行的上滑是同一次浮层进场的一部分，不是布局重排：用 token 里的 popup 时长与曲线。
    // MotionTokens 目前只有 popupIn 的 Float 版本，IntOffset 版本由同一组 token 拼出，等
    // MotionTokens 补上 popupInOffset 后直接换过去。
    val quoteSlideSpec = reducedOr(
        tween<IntOffset>(MotionTokens.PopupEnterMs, easing = MotionTokens.EaseOutQuint), motion)

    // 胶囊尺寸：Crossfade 内部是一个把「可见状态」都放进去的 Box，过渡期间按最宽的那个状态
    // 测量，过渡结束后只剩目标状态，宽度会从最宽直接掉到目标宽度 —— 3 动作行与色板行差约
    // 60dp，不补这一段就是硬跳。所以这里保留唯一一处尺寸动画，但规格取 panelSwapIn 同源的
    // 240ms / EaseOutQuint，跟 Crossfade 的淡入淡出同起同止，读起来是一次动作。
    val swapSizeSpec = reducedOr(
        tween<IntSize>(MotionTokens.PanelSwapInMs, easing = MotionTokens.EaseOutQuint), motion)

    // Entrance: the capsule grows out of the selection line instead of snapping into place.
    val entrance = remember(request.text, request.rect) { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(request.text, request.rect) {
        if (motion) entrance.animateTo(1f, enterSpec)
    }

    // 进场位移：胶囊优先落在选区上方（同 readerAnnotationBubblePlacement），所以内容从选区方向
    // 位移几 dp 再落位；选区贴着屏幕顶部时胶囊翻到选区下方，位移方向跟着翻。
    val enterOffset = with(density) {
        val reach = MotionTokens.PopupEnterOffsetDp.dp.toPx()
        if (anchor.top < ReaderSheetAboveClearance.toPx()) -reach else reach
    }

    // 退场：先按 selectionOut 淡出再把选区交回去，整块胶囊不会硬切消失。
    val exit = remember(request.text, request.rect) { Animatable(1f) }
    var dismissing by remember(request.text, request.rect) { mutableStateOf(false) }
    // The 「更多」 menu is its own window; while it is open a tap outside belongs to the menu, so the
    // sheet must not run its own outside-dismiss and swallow the menu's choice.
    var moreOpen by remember(request.text, request.rect, step) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val dismiss: () -> Unit = {
        if (!motion) {
            onDismiss()
        } else if (!dismissing) {
            dismissing = true
            scope.launch {
                exit.animateTo(0f, exitSpec)
                onDismiss()
            }
        }
    }

    // 主行只留三个最高频动作：一行六个 56dp 动作加关闭按钮约 378dp，超过手机可用宽度，
    // 末尾会被压扁（033 Crowded layouts），所以 编辑 / 角色 / 复制 收进「更多」菜单。
    val actions = listOf(
        ReaderSheetAction("note", "笔记", KubaiIcon.STICKY_NOTE) { onNote() },
        ReaderSheetAction("highlight", "标记", KubaiIcon.PAINTBRUSH,
            Color(ReaderMarkColors.first().second)) { step = ReaderSelectionStep.MARK_COLORS },
        // 划线 commits immediately: it is a single visual mark, not a colour choice. It uses the
        // reader's default ink rather than whatever colour was last picked for 标记, so tapping
        // 划线 never produces a surprise hue.
        ReaderSheetAction("underline", "划线", KubaiIcon.UNDERLINE) {
            onUnderline(style, ReaderMarkColors.first().second)
        },
    )
    val overflow = buildList {
        if (onEdit != null) add(ReaderSheetAction("edit", "编辑", KubaiIcon.PEN) { onEdit() })
        if (onRole != null) add(ReaderSheetAction("role", "角色", KubaiIcon.USERS) { onRole() })
        add(ReaderSheetAction("copy", "复制", KubaiIcon.COPY) { onCopy() })
    }

    // The popup's own enter value is the same 0.62/900 spring; the sheet drives itself from
    // MotionTokens.selectionIn instead so the spec stays in one place.
    ReaderSelectionPopup(anchor, motion, { if (!moreOpen) dismiss() }, dismissOnClickOutside) { _ ->
        Box(Modifier.graphicsLayer {
            // 位移与透明度都只走 graphicsLayer：进场时朝选区方向偏移几 dp 落位，退场时淡出。
            val enter = entrance.value
            alpha = enter.coerceIn(0f, 1f) * exit.value
            // 起始缩放取 027 第 2e/2f 的浮层入场值（PopupEnterScale），不再留本地常量。
            val from = MotionTokens.PopupEnterScale
            val grown = from + (1f - from) * enter
            scaleX = grown
            scaleY = grown
            translationY = enterOffset * (1f - enter).coerceIn(0f, 1f)
        }) {
            Column(Modifier.animateContentSize(swapSizeSpec)) {
                // The quoted line fades out first so the capsule settles into its final size
                // without the text reflowing the whole surface.
                AnimatedVisibility(request.quote.orEmpty().isNotBlank(),
                    enter = fadeIn(reducedOr(MotionTokens.popupFade, motion)) +
                        slideInVertically(quoteSlideSpec) { -it / 3 },
                    exit = fadeOut(exitSpec)) {
                    Text(request.quote.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                        color = ReaderSheetMuted, modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp))
                }
                // Crossfade (not AnimatedContent) so the surface measures to the widest of the two
                // states instead of collapsing to zero width mid-transition; the outer
                // animateContentSize(swapSizeSpec) then eases the width from that widest state down
                // to the target one instead of dropping it in one frame.
                Crossfade(step, animationSpec = swapSpec, label = "selection-step") { current ->
                    Row(Modifier.padding(start = 6.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        when (current) {
                            ReaderSelectionStep.ACTIONS -> {
                                val row = buildList {
                                    addAll(actions)
                                    if (overflow.isNotEmpty()) {
                                        add(ReaderSheetAction("more", "更多", KubaiIcon.MORE) { moreOpen = true })
                                    }
                                }
                                row.forEachIndexed { index, action ->
                                    val appear = remember(current, index) { Animatable(if (motion) 0f else 1f) }
                                    LaunchedEffect(current, index) {
                                        if (motion) {
                                            kotlinx.coroutines.delay(index * MotionTokens.SelectionStaggerMs.toLong())
                                            appear.animateTo(1f, itemSpec)
                                        }
                                    }
                                    if (action.id == "more") {
                                        Box {
                                            ReaderSheetActionButton(action, appear.value,
                                                tag = "reader_selection_more")
                                            DropdownMenu(expanded = moreOpen,
                                                onDismissRequest = { moreOpen = false }) {
                                                overflow.forEach { item ->
                                                    ReaderSheetMenuItem(item) {
                                                        moreOpen = false
                                                        item.onClick()
                                                    }
                                                }
                                            }
                                        }
                                    } else {
                                        ReaderSheetActionButton(action, appear.value)
                                    }
                                }
                                ReaderSheetCloseButton(dismiss)
                            }
                            ReaderSelectionStep.MARK_COLORS -> {
                                ReaderSheetBackButton { step = ReaderSelectionStep.ACTIONS }
                                ReaderMarkColorSwatches(color, "标记颜色") { picked ->
                                    color = picked; onMark(picked)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The capsule's tail sits 12dp in from the popup edge plus a 9dp tail, so a selection closer than
 * this to the top of the screen can no longer host the capsule above it — the popup flips below and
 * the entrance offset has to point up instead of down.
 */
private val ReaderSheetAboveClearance = 132.dp

// The sheet is always dark: it floats over arbitrary page content (white paper, sepia, night mode),
// so a fixed ink-on-dark surface stays legible and reads as a system overlay rather than as part of
// the book. Text is near-white with a warm tint; accents are per-action.
internal val ReaderSheetSurfaceToken = Color(0xFF23252B)
private val ReaderSheetInk = Color(0xFFF2F3F5)
private val ReaderSheetMuted = Color(0xFFA8ACB6)
private val ReaderSheetPressed = Color(0xFF34373F)

@Composable
private fun ReaderSheetActionButton(action: ReaderSheetAction, appear: Float,
    tag: String = "reader_action_${action.id}") {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // 压按反馈取 motionSpring（唯一事实来源），减弱动效 / 墨水屏下由 reducedOr 退化成 snap。
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    val scale by animateFloatAsState(if (pressed) 0.9f else 1f,
        animationSpec = reducedOr(motionSpring, motion), label = "action-press")
    Column(Modifier.width(56.dp).height(56.dp)
        .scale(scale * (0.7f + 0.3f * appear)).alpha(appear)
        .clip(RoundedCornerShape(14.dp))
        .background(if (pressed) ReaderSheetPressed else Color.Transparent)
        .testTag(tag)
        .semantics { contentDescription = action.label }
        .clickable(interactionSource = interaction, indication = null,
            onClick = action.onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        KubaiGlyphIcon(action.icon, action.accent, Modifier.size(20.dp))
        Spacer(Modifier.height(3.dp))
        Text(action.label, color = ReaderSheetInk, fontSize = 10.5.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, softWrap = false)
    }
}

/** One row of the 「更多」 menu: the low-frequency actions that no longer fit on the bar itself. */
@Composable
private fun ReaderSheetMenuItem(action: ReaderSheetAction, onSelect: () -> Unit) {
    DropdownMenuItem(
        text = { Text(action.label, fontSize = 13.sp, maxLines = 1, softWrap = false) },
        leadingIcon = { KubaiGlyphIcon(action.icon, action.accent, Modifier.size(18.dp)) },
        onClick = onSelect,
        modifier = Modifier.testTag("reader_action_${action.id}")
            .semantics { contentDescription = action.label },
    )
}

@Composable
private fun ReaderSheetCloseButton(onDismiss: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(Modifier.size(28.dp).clip(CircleShape)
        .clickable(interactionSource = interaction, indication = null, onClick = onDismiss)
        .testTag("reader_selection_close")
        .semantics { contentDescription = "关闭选区菜单" },
        contentAlignment = Alignment.Center) {
        KubaiGlyphIcon(KubaiIcon.CLOSE, modifier = Modifier.size(13.dp))
    }
}

@Composable
private fun ReaderSheetBackButton(onBack: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(Modifier.width(44.dp).height(56.dp).clip(RoundedCornerShape(14.dp))
        .clickable(interactionSource = interaction, indication = null, onClick = onBack)
        .testTag("reader_selection_back")
        .semantics { contentDescription = "返回" },
        contentAlignment = Alignment.Center) {
        Text("返回", color = ReaderSheetMuted, fontSize = 11.sp)
    }
}

@Composable
private fun ReaderMarkColorSwatches(selected: Long, label: String, onPick: (Long) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        ReaderMarkColors.forEach { (name, value) ->
            val active = selected == value
            Box(Modifier.size(30.dp).clip(CircleShape)
                .background(Color(value).copy(alpha = if (active) 1f else 0.82f))
                .border(if (active) 2.dp else 1.dp, if (active) ReaderSheetInk else Color(0x33FFFFFF), CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null,
                    onClick = { onPick(value) })
                .testTag("reader_color_$name")
                .semantics { contentDescription = "$name$label"; this.selected = active })
        }
    }
}
