package com.eyue.reader.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.BuildConfig
import com.eyue.reader.data.APP_RELEASES_URL
import com.eyue.reader.data.AppUpdateController
import com.eyue.reader.data.AppUpdateState
import com.eyue.reader.data.SilentInstall

internal const val PROJECT_ISSUES = "https://github.com/7Mrlan/ebook/issues"

internal fun openAuthorLink(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE).apply {
        selector = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try { context.startActivity(intent) }
    catch (_: ActivityNotFoundException) {
        try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: ActivityNotFoundException) { Toast.makeText(context, "未找到可打开链接的浏览器", Toast.LENGTH_SHORT).show() }
    }
}

@Composable internal fun BrowserLink(label: String, url: String, tag: String) {
    val context = LocalContext.current
    OutlinedButton(onClick = { openAuthorLink(context, url) }, modifier = Modifier.fillMaxWidth().testTag(tag)) {
        Text(label, Modifier.weight(1f))
        KubaiGlyphIcon(KubaiIcon.EXTERNAL, MaterialTheme.colorScheme.primary, Modifier.size(18.dp)
            .semantics { contentDescription = "在浏览器打开" })
    }
}

@Composable internal fun FeedbackContent() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("反馈时请附上软件版本、手机型号与复现步骤。日志或截图中的密钥、密码和私人内容请先遮盖。")
        BrowserLink("GitHub · 问题反馈", PROJECT_ISSUES, "feedback_github")
    }
}

@Composable internal fun AboutIntro(onOpenChangelog: () -> Unit = {}) {
    val context = LocalContext.current
    val update by AppUpdateController.state.collectAsState()
    val checking = update is AppUpdateState.Checking
    // A running download owns the controller's single job; tapping check then would do nothing.
    val busy = update is AppUpdateState.Downloading || update is AppUpdateState.Installing
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("洛书", style = MaterialTheme.typography.titleLarge)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("版本 ${BuildConfig.VERSION_NAME}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Muted)
            TextButton(onClick = { AppUpdateController.check() }, enabled = !checking && !busy,
                modifier = Modifier.testTag("settings_check_update")) {
                if (checking) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Text(if (checking) "检查中…" else "检查更新", Modifier.padding(start = 4.dp))
            }
        }
        UpdatePanel(update, context)
        Text("本地小说与漫画阅读器，支持 EPUB、TXT、MOBI、PDF、图片和漫画文件夹。管理个人书架，记录书签笔记，使用系统或 AI 语音朗读，并可选用 WebDAV 备份。", style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = onOpenChangelog, modifier = Modifier.testTag("settings_open_changelog")) { Text("更新日志") }
    }
}

/**
 * The only live block on an otherwise static page, so it gets a tinted strip rather than another
 * bordered card. Download progress reuses [BookProgressTrack] — the same rail the reader shows for
 * position — so an update reads as a page being turned, not as a system dialog.
 */
@Composable private fun UpdatePanel(update: AppUpdateState, context: Context) {
    if (update is AppUpdateState.Idle || update is AppUpdateState.Checking) return
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = appShape(14.dp),
        modifier = Modifier.fillMaxWidth().testTag("settings_update_result")) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (update) {
                is AppUpdateState.Failure -> {
                    Text("更新失败：${update.message}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("settings_update_error"))
                    TextButton(onClick = { AppUpdateController.check() }) { Text("重试") }
                }
                is AppUpdateState.Latest -> Text("已是最新版本", style = MaterialTheme.typography.titleSmall)
                is AppUpdateState.Unpublished -> {
                    Text("尚未发布新版本", style = MaterialTheme.typography.titleSmall)
                    ChangelogText(update.update.changelog)
                    TextButton(onClick = { openAuthorLink(context, update.update.releaseUrl) }) { Text("查看仓库") }
                }
                is AppUpdateState.Available -> {
                    Text("新版本 ${update.update.versionName}", style = MaterialTheme.typography.titleMedium)
                    ChangelogText(update.update.changelog)
                    Text("${android.text.format.Formatter.formatShortFileSize(context, update.update.sizeBytes)} · 下载后由你确认安装",
                        style = MaterialTheme.typography.bodySmall, color = Muted)
                    Button(onClick = { AppUpdateController.download(context) },
                        modifier = Modifier.fillMaxWidth().testTag("update_download")) { Text("下载更新") }
                }
                is AppUpdateState.Downloading -> {
                    Text("正在下载 ${update.update.versionName}", style = MaterialTheme.typography.titleMedium)
                    val fraction = if (update.total > 0) update.downloaded.toFloat() / update.total else 0f
                    val shown by animateFloatAsState(fraction.coerceIn(0f, 1f),
                        animationSpec = if (LocalAppMotionEnabled.current) tween(220) else snap(), label = "update-rail")
                    BookProgressTrack(progress = shown, detailed = true,
                        modifier = Modifier.fillMaxWidth().testTag("update_progress"))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(downloadSummary(update, context), Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall, color = Muted)
                        TextButton(onClick = { AppUpdateController.cancel() },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.testTag("update_cancel")) { Text("取消") }
                    }
                }
                is AppUpdateState.Ready -> {
                    Text("${update.update.versionName} 已下载", style = MaterialTheme.typography.titleMedium)
                    val hint = when {
                        update.silent == SilentInstall.Ready -> "通过 Shizuku 静默安装，装完自动打开"
                        update.silent == SilentInstall.NeedsPermission -> "授权 Shizuku 后可以静默安装"
                        update.needsPermission -> "需要先允许洛书安装应用"
                        else -> "装完洛书会自动重新打开"
                    }
                    Text(hint, style = MaterialTheme.typography.bodySmall,
                        color = if (update.needsPermission) MaterialTheme.colorScheme.error else Muted)
                    if (update.silent == SilentInstall.Unavailable && !update.needsPermission) {
                        Text("装上 Shizuku 后可跳过系统确认", style = MaterialTheme.typography.bodySmall, color = Muted)
                    }
                    Button(onClick = { AppUpdateController.install(context) },
                        modifier = Modifier.fillMaxWidth().testTag("update_install")) {
                        Text(when {
                            update.silent == SilentInstall.NeedsPermission -> "授权 Shizuku"
                            update.needsPermission -> "去允许安装"
                            else -> "安装"
                        })
                    }
                }
                AppUpdateState.Installing -> Text("等待你在系统弹窗中确认", style = MaterialTheme.typography.titleSmall)
                AppUpdateState.Installed -> Text("安装完成，重新打开后生效", style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

private fun downloadSummary(update: AppUpdateState.Downloading, context: Context): String {
    val done = android.text.format.Formatter.formatShortFileSize(context, update.downloaded)
    val total = android.text.format.Formatter.formatShortFileSize(context, update.total)
    val percent = if (update.total > 0) (update.downloaded * 100 / update.total).toInt() else 0
    return "$done / $total · $percent%"
}

/** Update notes run long; three lines is enough to judge whether to install. */
@Composable private fun ChangelogText(text: String) {
    if (text.isBlank()) return
    var expanded by remember(text) { mutableStateOf(false) }
    Text(text, style = MaterialTheme.typography.bodySmall, color = Muted,
        maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
    if (text.length > 80) TextButton(onClick = { expanded = !expanded },
        contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 24.dp)) {
        Text(if (expanded) "收起" else "展开更新说明", fontSize = 12.sp)
    }
}

@Composable internal fun CurrentChangelogContent() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.testTag("settings_current_changelog")) {
        Text("洛书 ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleLarge)
        Text("版本变化与安装包在 GitHub Releases 持续更新。", style = MaterialTheme.typography.bodyMedium)
        BrowserLink("GitHub · 更新日志", APP_RELEASES_URL, "changelog_github")
    }
}

@Composable internal fun LegalDocumentContent(name: String) {
    val context = LocalContext.current
    val text = remember(name, context) { context.assets.open("legal/$name.md").bufferedReader().use { it.readText() } }
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.testTag("legal_document_$name")) {
            text.split(Regex("\\r?\\n\\s*\\r?\\n")).forEach { paragraph ->
                val title = paragraph.startsWith("#")
                val line = paragraph.trimStart('#', ' ')
                val linkColor = MaterialTheme.colorScheme.primary
                val annotated = buildAnnotatedString {
                    append(line)
                    Regex("https?://[^\\s；，。]+").findAll(line).forEach { match ->
                        addLink(LinkAnnotation.Url(match.value, TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
                            LinkInteractionListener { link -> (link as? LinkAnnotation.Url)?.let { openAuthorLink(context, it.url) } }),
                            match.range.first, match.range.last + 1)
                    }
                }
                Text(annotated, style = if (title) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium)
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    BrowserLink("GitHub · 问题反馈", PROJECT_ISSUES, "legal_contact")
}

@Composable internal fun OpenSourceContent() {
    LegalDocumentContent("open_source")
    val context = LocalContext.current
    var selected by remember { mutableStateOf<String?>(null) }
    val files = remember(context) {
        context.assets.list("legal/licenses").orEmpty().sorted().map { "legal/licenses/$it" } +
            context.assets.list("fonts").orEmpty().filter { it.endsWith(".txt") }.sorted().map { "fonts/$it" }
    }
    Spacer(Modifier.height(12.dp))
    Text("许可证与上游声明", style = MaterialTheme.typography.titleSmall)
    Text("内置阅读字体：霞鹜文楷屏幕版、霞鹜臻楷、朱雀仿宋、小赖、悠哉。完整许可及版权声明随包保留。",
        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp))
    files.forEach { file -> TextButton(onClick = { selected = file }, modifier = Modifier.fillMaxWidth()) { Text(file.substringAfterLast('/')) } }
    selected?.let { file ->
        val content = remember(file) { context.assets.open(file).bufferedReader().use { it.readText() } }
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(file.substringAfterLast('/')) }, text = {
            SelectionContainer { Text(content, Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall) }
        }, confirmButton = { TextButton(onClick = { selected = null }) { Text("关闭") } })
    }
}
