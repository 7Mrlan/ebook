package com.eyue.reader.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.AppSkin
import kotlin.math.floor

@Composable internal fun AppNavigationBar(selected: Int, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalAppMotionEnabled.current
    val skin = LocalAppSkin.current
    Column(Modifier.fillMaxWidth().background(colors.background).navigationBarsPadding()) {
        HorizontalDivider(Modifier.padding(horizontal = 24.dp), color = colors.outlineVariant)
        BoxWithConstraints(Modifier.fillMaxWidth().height(68.dp)) {
            val cell = maxWidth / 3
            val spec: FiniteAnimationSpec<androidx.compose.ui.unit.Dp> = when {
                !motion -> snap()
                skin == AppSkin.PIXEL -> tween(260, easing = Easing { floor(it * 6) / 6 })
                else -> spring(dampingRatio = .8f, stiffness = 500f)
            }
            val position by animateDpAsState(cell * (selected.coerceIn(0, 2) + .5f) - 11.dp, spec, label = "navigation-indicator")
            Box(Modifier.offset { IntOffset(position.roundToPx(), 0) }.width(22.dp)
                .height(if (skin == AppSkin.EDITORIAL) 2.dp else 3.dp).background(colors.primary))
            Row(Modifier.fillMaxSize().selectableGroup()) {
                listOf(Triple("阅读", AppIcon.READ, 0), Triple("书架", AppIcon.LIBRARY, 1), Triple("设置", AppIcon.SETTINGS, 2)).forEach { (label, glyph, index) ->
                    val active = selected == index
                    val scale by animateFloatAsState(if (active) 1.04f else 1f,
                        if (motion) spring(dampingRatio = .65f, stiffness = 600f) else snap(), label = "navigation-icon-$index")
                    Column(Modifier.weight(1f).fillMaxHeight().selectable(active, role = Role.Tab,
                        onClick = { if (!active) onSelect(index) }).testTag("app_nav_$index"),
                        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(appIcon(glyph), label, Modifier.size(24.dp).graphicsLayer { scaleX = scale; scaleY = scale },
                            tint = if (active) colors.primary else colors.onSurfaceVariant)
                        Spacer(Modifier.height(5.dp))
                        Text(label, fontSize = 10.sp, color = if (active) colors.primary else colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
