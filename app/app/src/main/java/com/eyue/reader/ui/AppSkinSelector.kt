package com.eyue.reader.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.AppSkin

/**
 * 界面皮肤选择：两张预览卡并排。
 *
 * 皮肤是"底色"层面的变化，文字说不清楚，所以直接给缩略预览：
 * 蓝色是一张纸面上的白卡，玻璃是渐变底上的半透明卡。选中项用主色描边 + 勾，
 * 与设置页其余卡片同一套圆角、字号与留白。
 */
@Composable internal fun AppSkinSelector(skin: AppSkin, onSkin: (AppSkin) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SettingTag(Icons.Outlined.Palette, colors.primary)
            Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("界面主题", fontSize = 14.sp)
                Text("蓝色是纸面；玻璃给书架铺一层柔光底，导航与卡片才透得出玻璃质感",
                    color = colors.onSurfaceVariant, fontSize = 12.sp, lineHeight = 18.sp)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SkinTile("蓝色", "纸面", skin == AppSkin.BLUE, colors.primaryContainer, colors.surface, colors.onSurfaceVariant,
                false, { onSkin(AppSkin.BLUE) }, "settings_skin_blue", Modifier.weight(1f))
            SkinTile("玻璃", "柔光", skin == AppSkin.GLASS, Color(0xFFB4D3FF), Color.White, Color(0xFF5C6E8C),
                true, { onSkin(AppSkin.GLASS) }, "settings_skin_glass", Modifier.weight(1f))
        }
    }
}

@Composable private fun SkinTile(label: String, hint: String, selected: Boolean, base: Color, card: Color,
    muted: Color, gradient: Boolean, onClick: () -> Unit, tag: String, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Column(modifier.clip(shape)
        .background(if (selected) colors.primaryContainer.copy(alpha = .55f) else colors.surface)
        .border(if (selected) 1.5.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant, shape)
        .selectable(selected, role = Role.RadioButton, onClick = onClick)
        .testTag(tag).padding(10.dp)) {
        // 预览缩略图：蓝皮肤是纸面 + 白卡，玻璃皮肤是渐变 + 半透明卡。
        Canvas(Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(8.dp))) {
            if (gradient) {
                drawRect(Brush.linearGradient(
                    listOf(base, Color(0xFFD6C9FF), Color(0xFFC2EFE3)),
                    start = Offset.Zero, end = Offset(size.width, size.height)))
            } else drawRect(base)
            val inset = 8.dp.toPx()
            val cardTop = size.height * .28f
            drawRoundRect(
                color = if (gradient) card.copy(alpha = .55f) else card,
                topLeft = Offset(size.width * .30f, cardTop),
                size = Size(size.width * .46f, size.height * .52f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(5.dp.toPx())
            )
            drawRoundRect(
                color = Color.White.copy(alpha = if (gradient) .55f else .9f),
                topLeft = Offset(size.width * .30f + inset * .4f, cardTop + inset * .4f),
                size = Size(size.width * .46f - inset * .8f, size.height * .52f - inset * .8f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()),
                style = Stroke(0.8.dp.toPx())
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) colors.primary else colors.onSurface, modifier = Modifier.weight(1f))
            if (selected) Icon(Icons.Outlined.Check, "已选择", Modifier.size(15.dp), tint = colors.primary)
            else Text(hint, fontSize = 10.5.sp, color = muted)
        }
    }
}
