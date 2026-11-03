package com.eyue.reader.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.UnderlineStyle

/**
 * What the selection sheet is currently doing. 标记 and 划线 each own a second step so the colour
 * palette and the underline style are reachable in one tap, instead of only existing inside the
 * note dialog.
 */
internal enum class ReaderSelectionStep { ACTIONS, MARK_COLORS, UNDERLINE }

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
    val icon: ImageVector,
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
) {
    val size = LocalWindowInfo.current.containerSize
    val fallback = Rect(size.width / 2f, size.height / 2f, size.width / 2f + 1, size.height / 2f + 1)
    var step by remember(request.text, request.rect) { mutableStateOf(ReaderSelectionStep.ACTIONS) }
    var color by remember { mutableStateOf(ReaderMarkColors.first().second) }
    var style by remember { mutableStateOf(UnderlineStyle.STRAIGHT) }
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current

    // Entrance: the capsule grows out of the selection line instead of snapping into place.
    val entrance = remember(request.text, request.rect) { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(request.text, request.rect) {
        if (motion) entrance.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 900f))
    }

    val actions = buildList {
        add(ReaderSheetAction("note", "笔记", Icons.Outlined.StickyNote2) { onNote() })
        add(ReaderSheetAction("highlight", "标记", Icons.Outlined.FormatColorFill,
            ReaderMarkColors.first().second.let { Color(it) }) { step = ReaderSelectionStep.MARK_COLORS })
        add(ReaderSheetAction("underline", "划线", Icons.Outlined.FormatUnderlined) {
            step = ReaderSelectionStep.UNDERLINE
        })
        if (onEdit != null) add(ReaderSheetAction("edit", "编辑", Icons.Outlined.Edit) { onEdit() })
        if (onRole != null) add(ReaderSheetAction("role", "角色", Icons.Outlined.RecordVoiceOver) { onRole() })
        add(ReaderSheetAction("copy", "复制", Icons.Outlined.ContentCopy) { onCopy() })
    }

    ReaderSelectionPopup(request.rect ?: fallback, motion, onDismiss) { enter ->
        Box(Modifier.scale(0.86f + 0.14f * enter).alpha(enter.coerceIn(0f, 1f))) {
            Column(Modifier.animateContentSize(spring(dampingRatio = 0.8f, stiffness = 700f))) {
                // The quoted line fades out first so the capsule settles into its final size
                // without the text reflowing the whole surface.
                AnimatedVisibility(request.quote.orEmpty().isNotBlank(),
                    enter = fadeIn(tween(120)) + slideInVertically { -it / 3 },
                    exit = fadeOut(tween(90))) {
                    Text(request.quote.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                        color = ReaderSheetMuted, modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp))
                }
                // Crossfade (not AnimatedContent) so the surface measures to the widest of the two
                // states instead of collapsing to zero width mid-transition; animateContentSize then
                // lets the capsule breathe between steps.
                Crossfade(step, animationSpec = tween(160), label = "selection-step") { current ->
                    Row(Modifier.padding(start = 6.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        when (current) {
                            ReaderSelectionStep.ACTIONS -> {
                                actions.forEachIndexed { index, action ->
                                    val delayed = remember(current, index) { Animatable(if (motion) 0f else 1f) }
                                    LaunchedEffect(current, index) {
                                        if (motion) {
                                            kotlinx.coroutines.delay(index * 26L)
                                            delayed.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 1200f))
                                        }
                                    }
                                    ReaderSheetActionButton(action, delayed.value)
                                }
                                ReaderSheetCloseButton(onDismiss)
                            }
                            ReaderSelectionStep.MARK_COLORS -> {
                                ReaderSheetBackButton { step = ReaderSelectionStep.ACTIONS }
                                ReaderMarkColorSwatches(color, "标记颜色") { picked ->
                                    color = picked; onMark(picked)
                                }
                            }
                            ReaderSelectionStep.UNDERLINE -> {
                                ReaderSheetBackButton { step = ReaderSelectionStep.ACTIONS }
                                ReaderUnderlineStylePicker(style, onSelect = { style = it })
                                Spacer(Modifier.width(6.dp))
                                ReaderMarkColorSwatches(color, "划线颜色") { picked ->
                                    color = picked; onUnderline(style, picked)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// The sheet is always dark: it floats over arbitrary page content (white paper, sepia, night mode),
// so a fixed ink-on-dark surface stays legible and reads as a system overlay rather than as part of
// the book. Text is near-white with a warm tint; accents are per-action.
internal val ReaderSheetSurfaceToken = Color(0xFF23252B)
private val ReaderSheetInk = Color(0xFFF2F3F5)
private val ReaderSheetMuted = Color(0xFFA8ACB6)
private val ReaderSheetPressed = Color(0xFF34373F)

@Composable
private fun ReaderSheetActionButton(action: ReaderSheetAction, appear: Float) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.9f else 1f, label = "action-press")
    Column(Modifier.width(56.dp).height(56.dp)
        .scale(scale * (0.7f + 0.3f * appear)).alpha(appear)
        .clip(RoundedCornerShape(14.dp))
        .background(if (pressed) ReaderSheetPressed else Color.Transparent)
        .testTag("reader_action_${action.id}")
        .semantics { contentDescription = action.label }
        .clickable(interactionSource = interaction, indication = null,
            onClick = action.onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Icon(action.icon, contentDescription = null, modifier = Modifier.size(20.dp),
            tint = action.accent ?: ReaderSheetInk)
        Spacer(Modifier.height(3.dp))
        Text(action.label, color = ReaderSheetInk, fontSize = 10.5.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, softWrap = false)
    }
}

@Composable
private fun ReaderSheetCloseButton(onDismiss: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(Modifier.size(28.dp).clip(CircleShape)
        .clickable(interactionSource = interaction, indication = null, onClick = onDismiss)
        .testTag("reader_selection_close")
        .semantics { contentDescription = "关闭选区菜单" },
        contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(13.dp),
            tint = ReaderSheetMuted)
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
