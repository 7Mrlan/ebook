package com.eyue.reader.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.AppSkin

@Composable internal fun AppSkinSelector(selected: AppSkin, dark: Boolean, onSelect: (AppSkin) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(16.dp).testTag("settings_app_skin")) {
        Text("界面主题", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AppSkin.entries.forEach { skin ->
                val preview = appColors(skin, dark, LocalAppEinkMode.current)
                val shape = appShape(10.dp)
                Column(Modifier.weight(1f).appPanel(shape, preview.background)
                    .border(if (skin == selected) 1.5.dp else 1.dp, if (skin == selected) colors.primary else colors.outlineVariant, shape)
                    .selectable(skin == selected, role = Role.RadioButton, onClick = { onSelect(skin) })
                    .testTag("settings_skin_${skin.name.lowercase()}"), horizontalAlignment = Alignment.CenterHorizontally) {
                    Canvas(Modifier.fillMaxWidth().height(64.dp).padding(12.dp)) {
                        val radius = if (skin == AppSkin.PIXEL) 0f else 3.dp.toPx()
                        drawRoundRect(preview.primary, Offset(0f, 2.dp.toPx()), Size(size.width * .35f, 3.dp.toPx()), CornerRadius(radius))
                        val x = size.width * .4f
                        drawRoundRect(preview.secondaryContainer, Offset(x + 3.dp.toPx(), 16.dp.toPx()), Size(16.dp.toPx(), 27.dp.toPx()), CornerRadius(radius))
                        drawRoundRect(preview.primary, Offset(x, 13.dp.toPx()), Size(16.dp.toPx(), 27.dp.toPx()), CornerRadius(radius))
                        if (skin == AppSkin.TOON) drawRoundRect(preview.onSurface, Offset(x, 13.dp.toPx()), Size(16.dp.toPx(), 27.dp.toPx()), CornerRadius(radius), style = Stroke(1.dp.toPx()))
                        drawLine(preview.outlineVariant, Offset(0f, size.height - 1.dp.toPx()), Offset(size.width, size.height - 1.dp.toPx()), 2.dp.toPx())
                    }
                    Text(when (skin) { AppSkin.EDITORIAL -> "清简"; AppSkin.TOON -> "软糖"; AppSkin.PIXEL -> "点阵" },
                        color = preview.onBackground, fontSize = 12.sp, modifier = Modifier.padding(bottom = 12.dp))
                }
            }
        }
    }
}
