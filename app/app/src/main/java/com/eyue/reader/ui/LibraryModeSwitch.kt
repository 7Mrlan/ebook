package com.eyue.reader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.LibraryMode

/**
 * 小说 / 漫画：两个入口始终可见，选中项用主色文字加一条短下划线。
 * 仍是独立的模式筛选，不是书籍类型标签。
 */
@Composable internal fun LibraryModeSwitch(mode: LibraryMode, onMode: (LibraryMode) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.height(44.dp).selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
        listOf(LibraryMode.NOVEL to "小说", LibraryMode.COMIC to "漫画").forEach { (value, label) ->
            val selected = mode == value
            Column(Modifier.height(44.dp).clip(RoundedCornerShape(8.dp))
                .selectable(selected, role = Role.Tab, onClick = { if (!selected) onMode(value) })
                .testTag(if (value == LibraryMode.NOVEL) "mode_novel" else "mode_comic"),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, fontSize = 15.sp, maxLines = 1,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) colors.primary else colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp))
                Spacer(Modifier.height(4.dp))
                Box(Modifier.width(20.dp).height(3.dp)
                    .background(if (selected) colors.primary else androidx.compose.ui.graphics.Color.Transparent,
                        RoundedCornerShape(1.5.dp)))
            }
            if (value == LibraryMode.NOVEL) Spacer(Modifier.width(18.dp))
        }
    }
}
