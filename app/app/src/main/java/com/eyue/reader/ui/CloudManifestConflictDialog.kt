package com.eyue.reader.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.eyue.reader.data.Book

@Composable
internal fun CloudManifestConflictDialog(
    book: Book,
    busy: Boolean,
    onDismiss: () -> Unit,
    onUseLocalVersion: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        modifier = Modifier.testTag("cloud_manifest_conflict_dialog"),
        title = { Text("使用本地版本更新云端？") },
        text = {
            Text("《${book.title}》的云端书籍记录已在其他设备更改。确认后会丢弃本地待上传的断点归档，并以当前本地版本重新上传，覆盖云端当前版本。若要保留云端版本，请取消。")
        },
        confirmButton = {
            TextButton(onClick = onUseLocalVersion, enabled = !busy) {
                Text(if (busy) "正在确认…" else "使用此本地版本更新云端")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") } }
    )
}
