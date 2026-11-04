package com.eyue.reader.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuDropdownProvider
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuDataProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuProvider
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import com.eyue.reader.data.AnnotationKind
import com.eyue.reader.data.UnderlineStyle
import com.eyue.reader.data.ChineseTextConverter
import kotlinx.coroutines.CompletableDeferred

internal data class ReaderSelectedPassage(
    val chapter: Int,
    val page: Int,
    val start: Int,
    val end: Int,
    val quote: String,
    val raster: Boolean = false,
    val imagePath: String? = null,
    val anchor: Rect? = null
)


/** Keep a Han character (including supplementary glyphs) or punctuation as one grapheme. */
internal fun readerWordBounds(text: String, offset: Int): Pair<Int, Int> {
    if (text.isEmpty()) return 0 to 0
    val target = offset.coerceIn(text.indices)
    val index = if (target > 0 && Character.isSurrogatePair(text[target - 1], text[target])) target - 1 else target
    val graphemes = android.icu.text.BreakIterator.getCharacterInstance().apply { setText(text) }
    val end = graphemes.following(index)
    val start = graphemes.previous()
    val first = text.codePointAt(start)
    if (!Character.isLetterOrDigit(first) || Character.UnicodeScript.of(first) == Character.UnicodeScript.HAN) {
        return start to end
    }
    val words = android.icu.text.BreakIterator.getWordInstance().apply { setText(text) }
    val wordEnd = words.following(index)
    return words.previous() to wordEnd
}

/** Read-only text retains Compose's real selection handles and shares the pagination text engine. */
@Composable
internal fun ReaderSelectableText(
    text: AnnotatedString,
    style: TextStyle,
    chapter: Int,
    page: Int,
    pageStart: Int,
    selectionReset: Int,
    onAction: (ReaderSelectedPassage, AnnotationKind) -> Unit,
    /** Carries the palette/underline choice the sheet collected; falls back to [onAction]. */
    onActionStyled: ((ReaderSelectedPassage, AnnotationKind, Long, UnderlineStyle) -> Unit)? = null,
    modifier: Modifier = Modifier,
    onTextLayout: (TextLayoutResult) -> Unit = {},
    onTextTap: (Int, Rect) -> Unit = { _, _ -> },
    onEdit: ((ReaderSelectedPassage) -> Unit)? = null,
    selectionMenuEnabled: Boolean = true,
    paragraphSpacing: Float = ReaderParagraphGapEm,
    onRole: ((ReaderSelectedPassage) -> Unit)? = null,
    chineseConverter: ChineseTextConverter? = null,
    sourceContext: String? = null,
    onSelectionActive: (Boolean) -> Unit = {}
) {
    var value by remember(chapter, pageStart, text.text) { mutableStateOf(TextFieldValue(text)) }
    var toolbarVisible by remember(chapter, pageStart) { mutableStateOf(false) }
    var toolbarHandedOff by remember(chapter, pageStart, text.text) { mutableStateOf(false) }
    var toolbarRect by remember { mutableStateOf(Rect.Zero) }
    var pressOffset by remember(chapter, pageStart, text.text) { mutableStateOf<Int?>(null) }
    var narrowing by remember(chapter, pageStart, text.text) { mutableStateOf(false) }
    // Newer Compose routes text selection through the context-menu providers rather than
    // LocalTextToolbar; without these the platform's own menu is shown (verified on device: the
    // custom toolbar's showMenu was never called). Mirrors the upstream reader's approach.
    var contextMenuSession by remember(chapter, pageStart) { mutableStateOf<CompletableDeferred<Unit>?>(null) }
    var redirectedMenu by remember(chapter, pageStart) { mutableStateOf<CompletableDeferred<Unit>?>(null) }
    val latestValue by rememberUpdatedState(value)
    val latestAction by rememberUpdatedState(onAction)
    val latestActionStyled by rememberUpdatedState(onActionStyled)
    val latestTap by rememberUpdatedState(onTextTap)
    val latestEdit by rememberUpdatedState(onEdit)
    val latestRole by rememberUpdatedState(onRole)
    val latestMenuEnabled by rememberUpdatedState(selectionMenuEnabled)
    val latestSelectionActive by rememberUpdatedState(onSelectionActive)
    var textLayout by remember(chapter, pageStart, text.text) { mutableStateOf<TextLayoutResult?>(null) }
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val pointerConfiguration = LocalViewConfiguration.current
    val clipboard = LocalClipboardManager.current
    val focus = LocalFocusManager.current
    val view = LocalView.current
    val paragraphTransformation = remember(style.fontSize, paragraphSpacing, chineseConverter, sourceContext, pageStart) {
        var previous: Pair<AnnotatedString, androidx.compose.ui.text.input.TransformedText>? = null
        VisualTransformation { input ->
            previous?.takeIf { it.first == input }?.second ?: readerParagraphText(input, style, paragraphSpacing, chineseConverter, sourceContext, pageStart)
                .also { previous = input to it }
        }
    }
    LaunchedEffect(value.selection.collapsed, selectionMenuEnabled) {
        latestSelectionActive(!value.selection.collapsed && selectionMenuEnabled)
    }
    DisposableEffect(Unit) { onDispose { latestSelectionActive(false) } }
    // Compose can cancel its menu request when the range changes. Apply the initial press
    // outside that request and keep our menu open for the resulting selection update.
    LaunchedEffect(toolbarVisible, value.selection.collapsed, text.text) {
        if (!toolbarVisible || value.selection.collapsed) return@LaunchedEffect
        val offset = pressOffset ?: return@LaunchedEffect
        pressOffset = null
        val (start, end) = readerWordBounds(text.text, offset)
        val range = TextRange(start, end)
        if (range == value.selection) return@LaunchedEffect
        redirectedMenu = contextMenuSession
        narrowing = true
        try {
            value = value.copy(selection = range)
            withFrameNanos { }
        } finally { narrowing = false }
    }
    LaunchedEffect(selectionReset) {
        pressOffset = null
        toolbarVisible = false
        if (!value.selection.collapsed) {
            value = value.copy(selection = TextRange(value.selection.min))
            focus.clearFocus()
        }
        toolbarHandedOff = false
    }
    val toolbar = remember(chapter, pageStart, text.text) {
        object : TextToolbar {
            override val status: TextToolbarStatus
                get() = if (toolbarVisible && !toolbarHandedOff && latestMenuEnabled) TextToolbarStatus.Shown else TextToolbarStatus.Hidden

            override fun showMenu(
                rect: Rect,
                onCopyRequested: (() -> Unit)?,
                onPasteRequested: (() -> Unit)?,
                onCutRequested: (() -> Unit)?,
                onSelectAllRequested: (() -> Unit)?
            ) {
                // The native selection manager may request its toolbar again after losing
                // focus. An annotation/editor owns this selection until its parent resets it.
                if (toolbarHandedOff || !latestMenuEnabled) return
                toolbarRect = rect
                toolbarVisible = true
            }

            override fun hide() { if (!narrowing) toolbarVisible = false }
        }
    }
    // Selection in current Compose arrives here, not through LocalTextToolbar. Suspending until the
    // sheet closes is what keeps the platform from drawing its own menu over ours.
    val contextMenu = remember(chapter, pageStart, text.text) {
        object : TextContextMenuProvider {
            override suspend fun showTextContextMenu(dataProvider: TextContextMenuDataProvider) {
                // dataProvider is unused on purpose: the sheet reads `value.selection`, which is the
                // reader's own source of truth for what is selected.
                if (toolbarHandedOff || !latestMenuEnabled) return
                val session = CompletableDeferred<Unit>()
                contextMenuSession?.complete(Unit)
                contextMenuSession = session
                toolbarVisible = true
                try { session.await() } finally {
                    if (contextMenuSession === session) {
                        contextMenuSession = null
                        if (redirectedMenu !== session) toolbarVisible = false
                    }
                    if (redirectedMenu === session) redirectedMenu = null
                }
            }
        }
    }
    CompositionLocalProvider(
        LocalTextToolbar provides toolbar,
        LocalTextContextMenuToolbarProvider provides contextMenu,
        LocalTextContextMenuDropdownProvider provides contextMenu,
    ) {
        BasicTextField(
            value = value.copy(annotatedString = text),
            onValueChange = { newValue ->
                if (newValue.selection.collapsed) toolbarVisible = false
                value = newValue.copy(annotatedString = text)
            },
            readOnly = true,
            textStyle = style,
            visualTransformation = paragraphTransformation,
            onTextLayout = { textLayout = it; onTextLayout(it) },
            modifier = modifier.onGloballyPositioned { coordinates = it }.readerAnnotationUnderlines(style.color) { textLayout }
                .semantics { contentDescription = "阅读正文" }.pointerInput(chapter, pageStart, text, paragraphTransformation) {
                // Observe a short tap before the parent's Final pass; selection and scrolling
                // still belong to BasicTextField and the surrounding reader.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (value.selection.collapsed && latestMenuEnabled) {
                        toolbarHandedOff = false
                        pressOffset = textLayout?.let { readerTextTapOffset(it, down.position) }?.let {
                            paragraphTransformation.filter(text).offsetMapping.transformedToOriginal(it)
                        }
                    } else pressOffset = null
                    var moved = false
                    var released = false
                    var upTime = down.uptimeMillis
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if ((change.position - down.position).getDistance() > pointerConfiguration.touchSlop) {
                            if (!moved && change.uptimeMillis - down.uptimeMillis < pointerConfiguration.longPressTimeoutMillis)
                                pressOffset = null
                            moved = true; toolbarVisible = false
                        }
                        upTime = change.uptimeMillis
                        released = !change.pressed
                    } while (!released)
                    if (released && !moved && upTime - down.uptimeMillis < pointerConfiguration.longPressTimeoutMillis) {
                        pressOffset = null
                        val layout = textLayout
                        val place = coordinates
                        if (layout != null && place?.isAttached == true) readerTextTapOffset(layout, down.position)?.let { offset ->
                            val glyph = layout.getBoundingBox(offset)
                            val originalOffset = paragraphTransformation.filter(text).offsetMapping.transformedToOriginal(offset)
                            latestTap(pageStart + originalOffset, Rect(place.localToWindow(glyph.topLeft), place.localToWindow(glyph.bottomRight)))
                        }
                    }
                }
            }
        )
    }
    if (toolbarVisible && !toolbarHandedOff && selectionMenuEnabled && !value.selection.collapsed) {
        val location = IntArray(2).also(view::getLocationInWindow)
        // The context-menu path never reports a rect, so derive the selection's real bounds from the
        // laid-out text. Falling back to toolbarRect would anchor the sheet at (0,0) — the top of the
        // screen — which is exactly what it looked like before.
        val anchor = run {
            val layout = textLayout
            val place = coordinates
            val selection = value.selection
            if (layout != null && place?.isAttached == true && !selection.collapsed) {
                val mapping = paragraphTransformation.filter(text).offsetMapping
                val start = mapping.originalToTransformed(selection.min).coerceIn(0, layout.layoutInput.text.length)
                val end = mapping.originalToTransformed(selection.max).coerceIn(start, layout.layoutInput.text.length)
                if (end > start) {
                    val first = layout.getBoundingBox(start)
                    val line = layout.getLineForOffset(start)
                    val lastOnLine = minOf(end, layout.getLineEnd(line)) - 1
                    val last = layout.getBoundingBox(maxOf(start, lastOnLine))
                    val topLeft = place.localToWindow(androidx.compose.ui.geometry.Offset(first.left, first.top))
                    val bottomRight = place.localToWindow(androidx.compose.ui.geometry.Offset(last.right, first.bottom))
                    Rect(topLeft.x, topLeft.y, maxOf(topLeft.x + 1f, bottomRight.x),
                        maxOf(topLeft.y + 1f, bottomRight.y))
                } else toolbarRect.translate(location[0].toFloat(), location[1].toFloat())
            } else toolbarRect.translate(location[0].toFloat(), location[1].toFloat())
        }
        // The same sheet the engine reader draws: dark capsule, icon actions, colour palette and
        // underline style, so every format looks and behaves identically.
        fun selectedPassage(): ReaderSelectedPassage? {
            val selected = latestValue.selection
            val start = selected.min.coerceIn(0, text.length)
            val end = selected.max.coerceIn(start, text.length)
            return if (end > start) ReaderSelectedPassage(chapter, page, pageStart + start, pageStart + end,
                text.text.substring(start, end), anchor = anchor) else null
        }
        ReaderSelectionSheet(
            request = ReaderSelectionRequest(
                text = text.text.substring(latestValue.selection.min.coerceIn(0, text.length),
                    latestValue.selection.max.coerceIn(0, text.length)),
                quote = null,
                rect = anchor,
                anchorReady = true,
            ),
            onDismiss = {
                // Dismissing must also drop the selection, otherwise the handles and highlight stay
                // on screen with no way to act on them.
                toolbarVisible = false
                toolbarHandedOff = true
                contextMenuSession?.complete(Unit)
                value = value.copy(selection = TextRange(value.selection.max))
                focus.clearFocus()
            },
            onNote = {
                selectedPassage()?.let { passage ->
                    toolbarHandedOff = true; toolbarVisible = false
                    contextMenuSession?.complete(Unit)
                    latestAction(passage, AnnotationKind.NOTE)
                }
            },
            onMark = { color ->
                selectedPassage()?.let { passage ->
                    toolbarHandedOff = true; toolbarVisible = false
                    contextMenuSession?.complete(Unit)
                    val styled = latestActionStyled
                    if (styled != null) styled(passage, AnnotationKind.HIGHLIGHT, color, UnderlineStyle.STRAIGHT)
                    else latestAction(passage, AnnotationKind.HIGHLIGHT)
                }
            },
            onUnderline = { style, color ->
                selectedPassage()?.let { passage ->
                    toolbarHandedOff = true; toolbarVisible = false
                    contextMenuSession?.complete(Unit)
                    val styled = latestActionStyled
                    if (styled != null) styled(passage, AnnotationKind.UNDERLINE, color, style)
                    else latestAction(passage, AnnotationKind.UNDERLINE)
                }
            },
            onCopy = {
                clipboard.setText(AnnotatedString(
                    value.annotatedString.text.substring(value.selection.min, value.selection.max)))
                toolbarVisible = false
                contextMenuSession?.complete(Unit)
                value = value.copy(selection = TextRange(value.selection.max))
                focus.clearFocus()
            },
            onEdit = onEdit?.let { edit ->
                {
                    selectedPassage()?.let { passage ->
                        toolbarHandedOff = true; toolbarVisible = false
                        contextMenuSession?.complete(Unit)
                        edit(passage)
                    }
                }
            },
            onRole = onRole?.let { role ->
                {
                    selectedPassage()?.let { passage ->
                        toolbarHandedOff = true; toolbarVisible = false
                        contextMenuSession?.complete(Unit)
                        role(passage)
                    }
                }
            },
        )
    }
}
