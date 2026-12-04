package com.eyue.reader.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.IconAppearance
import com.eyue.reader.data.IconColorMode

/**
 * 图标配色设置。与 Kubai 站点一致：混合（每个图标自带主色）、单色（界面墨色）、
 * 自定义（一个颜色套到所有图标）。下方一行色板可直接选，另有一个色盘可以自由取色。
 *
 * 只换颜色，不换图形：双色结构（浅色主体 = 主色 40% 混白）和点击动效保持不变。
 * 应用设置与书内设置各自渲染这一块，保存到各自的状态里。
 */
@Composable
internal fun IconColorSettings(
    appearance: IconAppearance,
    onChange: (IconAppearance) -> Unit,
    tagPrefix: String,
) {
    val colors = MaterialTheme.colorScheme
    val modes = listOf(
        IconColorMode.MIXED to "混合",
        IconColorMode.MONO to "单色",
        IconColorMode.CUSTOM to "自定义",
    )
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("图标配色", fontSize = 14.sp)
                Text("只换颜色，双色与点击动效不变", color = Muted, fontSize = 12.sp)
            }
        }
        // 三个模式：与站点同一套分段控件语言（模式 g 的滑动胶囊）。
        Row(Modifier.fillMaxWidth().clip(appShape(10.dp))
            .background(colors.onSurface.copy(alpha = .05f)).padding(3.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            modes.forEach { (mode, label) ->
                val on = appearance.mode == mode
                val interaction = rememberPressInteraction()
                Box(Modifier.weight(1f).height(34.dp)
                    .clip(appShape(8.dp))
                    .background(if (on) colors.surface else Color.Transparent)
                    .pressTint(interaction, 8.dp)
                    .selectable(on, interactionSource = interaction, indication = null,
                        role = Role.RadioButton, onClick = { onChange(appearance.copy(mode = mode)) })
                    .testTag("${tagPrefix}_${mode.name.lowercase()}"),
                    contentAlignment = Alignment.Center) {
                    Text(label, fontSize = 12.sp, color = if (on) colors.primary else colors.onSurfaceVariant,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
        if (appearance.mode == IconColorMode.CUSTOM) {
            IconColorPicker(appearance.color, tagPrefix) { onChange(appearance.copy(mode = IconColorMode.CUSTOM, color = it)) }
        }
        // 预览：用同一份配色画一排图标，切模式时立刻看到效果。
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            CompositionLocalProvider(LocalIconAppearance provides appearance) {
                listOf(KubaiIcon.READ, KubaiIcon.LIBRARY, KubaiIcon.SETTINGS, KubaiIcon.HEADPHONES, KubaiIcon.CLOUD)
                    .forEach { KubaiGlyphIcon(it, modifier = Modifier.size(26.dp)) }
            }
        }
    }
}

/** 预设色板 + 一个可拖动的色盘（HSV：横轴色相、纵轴明度）。 */
@Composable
private fun IconColorPicker(selected: Long, tagPrefix: String, onPick: (Long) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconAppearance.Presets.forEach { value ->
                val active = selected == value
                Box(Modifier.size(30.dp).clip(CircleShape).background(Color(value))
                    .border(if (active) 2.dp else 1.dp,
                        if (active) colors.onSurface else colors.outlineVariant, CircleShape)
                    .clickable(interactionSource = rememberPressInteraction(), indication = null) { onPick(value) }
                    .testTag("${tagPrefix}_preset_${value.toString(16)}"))
            }
        }
        // 色盘：横向色相、纵向明度。拖动即时取色，不需要打开系统取色器。
        var hue by remember { androidx.compose.runtime.mutableFloatStateOf(hsvOf(selected).first) }
        var value by remember { androidx.compose.runtime.mutableFloatStateOf(hsvOf(selected).second) }
        Canvas(Modifier.fillMaxWidth().height(120.dp).clip(appShape(12.dp))
            .testTag("${tagPrefix}_wheel")
            .pointerInput(Unit) {
                // 色盘是 2D 拖动：横向色相、纵向明度，按下即取色，拖动连续跟手。
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    fun apply(p: androidx.compose.ui.geometry.Offset) {
                        hue = (p.x / size.width).coerceIn(0f, 1f)
                        value = (1f - p.y / size.height).coerceIn(0f, 1f)
                        onPick(hsvColor(hue, value))
                    }
                    apply(down.position)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        apply(change.position)
                    }
                }
            }) {
            drawRect(Brush.horizontalGradient(hueStops))
            drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent)))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.White.copy(alpha = .85f))),
                topLeft = Offset(0f, size.height * .55f), size = androidx.compose.ui.geometry.Size(size.width, size.height * .45f))
            val cx = hue * size.width
            val cy = (1f - value) * size.height
            drawCircle(Color.White, 7.dp.toPx(), Offset(cx, cy))
            drawCircle(Color.Black.copy(alpha = .35f), 7.dp.toPx(), Offset(cx, cy),
                style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
        }
        Text("#%06X".format(selected and 0xFFFFFF), fontSize = 11.5.sp, color = Muted,
            modifier = Modifier.semantics { contentDescription = "当前图标颜色" })
    }
}

private val hueStops: List<Color> = List(13) { i -> Color(hsvColor(i / 12f, 1f)) }

private fun hsvColor(h: Float, v: Float): Long {
    val hue = (h.coerceIn(0f, 1f) * 360f)
    val s = 0.75f
    val c = v * s
    val x = c * (1 - kotlin.math.abs((hue / 60f) % 2 - 1))
    val m = v - c
    val (r, g, b) = when {
        hue < 60 -> Triple(c, x, 0f)
        hue < 120 -> Triple(x, c, 0f)
        hue < 180 -> Triple(0f, c, x)
        hue < 240 -> Triple(0f, x, c)
        hue < 300 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    fun ch(f: Float) = ((f + m).coerceIn(0f, 1f) * 255f).toLong()
    return 0xFF000000L or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
}

private fun hsvOf(argb: Long): Pair<Float, Float> {
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val max = maxOf(r, g, b); val min = minOf(r, g, b)
    val v = max
    if (max - min < 1e-4f) return 0f to v
    val d = max - min
    val h = when (max) {
        r -> ((g - b) / d + if (g < b) 6f else 0f)
        g -> (b - r) / d + 2f
        else -> (r - g) / d + 4f
    } / 6f
    return h to v
}
