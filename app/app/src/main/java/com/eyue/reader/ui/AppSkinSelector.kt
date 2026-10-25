package com.eyue.reader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
/**
 * 界面主题只剩一套蓝色，这里只展示当前外观，不提供切换。
 */
@Composable internal fun AppSkinSelector() {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp).testTag("settings_app_skin"),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(30.dp).background(colors.primary,
            RoundedCornerShape(topStart = 9.dp, topEnd = 9.dp, bottomEnd = 9.dp, bottomStart = 4.dp)),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Palette, null, Modifier.size(18.dp), tint = colors.onPrimary)
        }
        Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("界面主题", fontSize = 14.sp)
            Text("简洁蓝色界面", fontSize = 12.sp, lineHeight = 18.sp, color = colors.onSurfaceVariant)
        }
        Text("BLUE", fontSize = 12.sp, color = colors.primary)
    }
}
