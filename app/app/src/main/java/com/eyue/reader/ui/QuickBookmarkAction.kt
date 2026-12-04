package com.eyue.reader.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

@Composable internal fun QuickBookmarkAction(marked: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val motion = LocalAppMotionEnabled.current
    val shift = remember { Animatable(0f) }
    var previous by remember { mutableStateOf(marked) }
    LaunchedEffect(marked, motion) {
        if (previous != marked && motion) {
            previous = marked
            shift.snapTo(-5f)
            shift.animateTo(0f, spring(dampingRatio = .55f, stiffness = 600f))
        } else { previous = marked; shift.snapTo(0f) }
    }
    val colors = MaterialTheme.colorScheme
    IconButton(onClick = onClick, modifier = modifier.semantics {
        contentDescription = "快速添加书签"
        stateDescription = if (marked) "已添加书签" else "未添加书签"
    }) {
        KubaiGlyphIcon(KubaiIcon.BOOKMARK, if (marked) colors.primary else colors.onSurface,
            Modifier.graphicsLayer { translationY = shift.value.dp.toPx() })
    }
}
