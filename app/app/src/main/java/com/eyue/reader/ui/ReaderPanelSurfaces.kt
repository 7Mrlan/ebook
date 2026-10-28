package com.eyue.reader.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    // The default drag handle occupies 48dp. Constrain the content rather than the modal's
    // anchor modifier, so nested scrolling cannot grow or move the half-screen surface.
    val contentHeight = with(LocalDensity.current) {
        (LocalWindowInfo.current.containerSize.height.toDp() * .5f - 48.dp).coerceAtLeast(1.dp)
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetGesturesEnabled = false,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = appShape(24.dp),
    ) {
        ReaderDialogAppearance(settings)
        Column(Modifier.fillMaxWidth().height(contentHeight).testTag("reader_fixed_half_sheet"), content = content)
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
        ReaderDialogAppearance(settings)
        Surface(Modifier.fillMaxSize().testTag("reader_contents_fullscreen"), color = MaterialTheme.colorScheme.surface) {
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
