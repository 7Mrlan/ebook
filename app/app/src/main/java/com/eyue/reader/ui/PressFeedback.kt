package com.eyue.reader.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * 统一的按压反馈：按下时在控件自己的圆角里铺一层极淡的主色，不画 Material 涟漪。
 *
 * Material 默认涟漪是一块方形/胶囊形灰罩，在浅色纸面和玻璃卡片上都很显眼，
 * 设置页的夜间模式分段、字体行、阅读配置芯片都因此出现过"灰色方框"。
 * 这里按界面连续性规范第 6 节：按下只加亮控件本身，形状与控件一致。
 *
 * 用法：控件自己建 interaction，clickable/selectable/toggleable 传
 * `interactionSource = interaction, indication = null`，再挂本 Modifier。
 */
@Composable
internal fun Modifier.pressTint(
    interaction: MutableInteractionSource,
    radius: Dp,
    shape: Boolean = true,
    strength: Float = 1f,
): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val tint = MaterialTheme.colorScheme.primary
    val dark = LocalAppDarkTheme.current
    val alpha by animateFloatAsState(
        if (pressed) (if (dark) .10f else .07f) * strength else 0f,
        tween(120), label = "press_tint")
    val radiusPx = with(LocalDensity.current) { radius.toPx() }
    val clipped = if (shape) clip(RoundedCornerShape(radius)) else this
    return clipped.drawBehind {
        if (alpha > 0.001f) drawRoundRect(
            color = tint.copy(alpha = alpha),
            cornerRadius = CornerRadius(radiusPx, radiusPx)
        )
    }
}

/** 一行按下反馈的 interaction，省去每个调用点重复 remember。 */
@Composable
internal fun rememberPressInteraction(): MutableInteractionSource = remember { MutableInteractionSource() }

/**
 * 封面、图片这类不该被灰罩盖住的表面：按下时轻微缩到 0.97，不画任何遮罩。
 * 用在 combinedClickable 上时同样传 indication = null。
 */
@Composable
internal fun Modifier.pressScale(interaction: MutableInteractionSource, scaleTo: Float = .97f): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) scaleTo else 1f, motionSpring, label = "press_scale")
    return graphicsLayer { scaleX = scale; scaleY = scale }
}
