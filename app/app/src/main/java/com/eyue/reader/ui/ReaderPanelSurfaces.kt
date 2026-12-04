package com.eyue.reader.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.eyue.reader.data.ReaderSettings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderFixedHalfSheet(
    settings: ReaderSettings,
    title: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    // The default drag handle occupies 48dp. The sheet now opens taller than half-screen:
    // the settings list is long, and a 50% sheet forced every panel into a narrow inner
    // scroll while its first section sat outside it. One height, one scroll per panel.
    val contentHeight = with(LocalDensity.current) {
        (LocalWindowInfo.current.containerSize.height.toDp() * .74f - 48.dp).coerceAtLeast(1.dp)
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
        shape = appShape(24.dp),
    ) {
        ReaderDialogAppearance(settings)
        Column(Modifier.fillMaxWidth().height(contentHeight).testTag("reader_fixed_half_sheet")) {
            Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 20.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("reader_panel_close")) {
                    KubaiGlyphIcon(KubaiIcon.CLOSE, MaterialTheme.colorScheme.onSurfaceVariant, Modifier.size(22.dp))
                }
            }
            content()
        }
    }
}

@Composable
internal fun ReaderContentsReturnButton(dark: Boolean, onClose: () -> Unit) {
    IconButton(onClick = onClose, modifier = Modifier.size(48.dp).testTag("reader_contents_close")
        .semantics { contentDescription = "返回阅读" }) {
        ReaderSearchGlyph("sword", dark)
    }
}

@Composable
internal fun ReaderFullscreenContents(
    settings: ReaderSettings,
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
    )) {
        // 全屏面板独有：Dialog 无内置进场动画（半屏用 M3 ModalBottomSheet 自带滑入），
        // 这里做 alpha 淡入，spec c 的"面板展开"连续性；位移/缩放走 snap 由门控统一退化。
        val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
        val fade = remember { Animatable(0f) }
        LaunchedEffect(Unit) { fade.animateTo(1f, reducedOr(MotionTokens.expandFull, motion)) }
        ReaderDialogAppearance(settings)
        Surface(Modifier.fillMaxSize().testTag("reader_contents_fullscreen").graphicsLayer { alpha = fade.value },
            color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ReaderContentsReturnButton(settings.nightMode, onClose)
                    Text("目录", Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.titleLarge)
                }
                HorizontalDivider()
                Column(Modifier.fillMaxWidth().weight(1f), content = content)
            }
        }
    }
}
