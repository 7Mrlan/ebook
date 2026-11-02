package com.eyue.reader.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.eyue.reader.data.Book
import com.eyue.reader.data.BookFormat
import com.eyue.reader.data.openDocumentStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest

internal enum class ReaderSourceReloadPolicy { ASK, WHEN_IDLE, MANUAL }

/** Global user choice; changing it never edits or reloads a book by itself. */
internal object ReaderSourceReloadPolicyStore {
    private const val PREFS = "reader_source_reload"
    private const val KEY_POLICY = "policy"

    fun read(context: Context): ReaderSourceReloadPolicy = runCatching {
        ReaderSourceReloadPolicy.valueOf(preferences(context).getString(KEY_POLICY, null).orEmpty())
    }.getOrDefault(ReaderSourceReloadPolicy.ASK)

    fun write(context: Context, policy: ReaderSourceReloadPolicy) {
        preferences(context).edit().putString(KEY_POLICY, policy.name).apply()
    }

    internal fun preferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

internal sealed interface ReaderSourceReloadCheck {
    data object NotApplicable : ReaderSourceReloadCheck
    data object NotChecked : ReaderSourceReloadCheck
    data object Checking : ReaderSourceReloadCheck
    data object Unchanged : ReaderSourceReloadCheck
    data class Changed(val expectedSha256: String, val actualSha256: String) : ReaderSourceReloadCheck
    data class Failed(val message: String) : ReaderSourceReloadCheck
}

internal data class ReaderSourceReloadDetection(
    val policy: ReaderSourceReloadPolicy,
    val result: ReaderSourceReloadCheck,
    /** Call only from an explicit user action; it performs a read-only streaming hash check. */
    val requestCheck: () -> Unit
)

/** Persistent three-way preference intended for the engine reader's settings panel. */
@Composable
internal fun ReaderSourceReloadPolicySettings() {
    val context = LocalContext.current.applicationContext
    val preferences = remember(context) { ReaderSourceReloadPolicyStore.preferences(context) }
    var policy by remember(preferences) { mutableStateOf(ReaderSourceReloadPolicyStore.read(context)) }
    DisposableEffect(preferences, context) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == "policy") policy = ReaderSourceReloadPolicyStore.read(context)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    ReaderSettingSection("外部原件变化", "只读取外部 EPUB 原件的摘要；发现变化后由阅读流程确认如何处理。") {
        ReaderSettingOptions("检查") {
            listOf(
                ReaderSourceReloadPolicy.ASK to "询问",
                ReaderSourceReloadPolicy.WHEN_IDLE to "空闲时",
                ReaderSourceReloadPolicy.MANUAL to "手动"
            ).forEach { (value, label) ->
                ReaderSettingChoice(label, policy == value, {
                    policy = value
                    ReaderSourceReloadPolicyStore.write(context, value)
                }, Modifier.weight(1f).testTag("reader_source_reload_${value.name.lowercase()}"))
            }
        }
        Text(when (policy) {
            ReaderSourceReloadPolicy.ASK -> "返回阅读时检查并提示，确认后再由阅读流程决定下一步。"
            ReaderSourceReloadPolicy.WHEN_IDLE -> "返回阅读时检查；是否等到空闲再处理由阅读流程决定。"
            ReaderSourceReloadPolicy.MANUAL -> "只在你主动请求检查时读取原件。"
        }, Modifier.fillMaxWidth().padding(top = 6.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Checks only on lifecycle resume (except MANUAL) or when [ReaderSourceReloadDetection.requestCheck]
 * is called. The original is streamed through SHA-256; it is never copied into a byte array here.
 */
@Composable
internal fun rememberReaderSourceReloadDetection(book: Book): ReaderSourceReloadDetection {
    val context = LocalContext.current.applicationContext
    val policy = rememberReaderSourceReloadPolicy()
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val source = book.sourceUri
    val expected = book.sourceSha256
    val applicable = book.format == BookFormat.EPUB && !book.cloudOnly && !book.sourceLinked &&
        !book.sourcePath.isNullOrBlank() && !source.isNullOrBlank() && expected?.matches(Regex("[a-fA-F0-9]{64}")) == true

    var result by remember(book.id, book.contentVersion, source, expected, applicable) {
        mutableStateOf(if (applicable) ReaderSourceReloadCheck.NotChecked else ReaderSourceReloadCheck.NotApplicable)
    }
    var generation by remember(book.id, book.contentVersion, source, expected, applicable) { mutableStateOf(0L) }
    var checkJob by remember(book.id, book.contentVersion, source, expected, applicable) { mutableStateOf<Job?>(null) }

    val requestCheck: () -> Unit = {
        if (applicable) {
            val request = ++generation
            checkJob?.cancel()
            result = ReaderSourceReloadCheck.Checking
            checkJob = scope.launch {
                val outcome = try {
                    val actual = withContext(Dispatchers.IO) { hashDocument(context, requireNotNull(source)) }
                    if (actual.equals(expected, ignoreCase = true)) ReaderSourceReloadCheck.Unchanged
                    else ReaderSourceReloadCheck.Changed(requireNotNull(expected), actual)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    ReaderSourceReloadCheck.Failed(error.message ?: "无法读取外部 EPUB 原件")
                }
                if (generation == request) result = outcome
            }
        }
    }
    val latestRequest by rememberUpdatedState(requestCheck)
    val currentPolicy by rememberUpdatedState(policy)
    LaunchedEffect(policy, book.id, book.contentVersion, source, expected, applicable) {
        if (policy == ReaderSourceReloadPolicy.MANUAL && result == ReaderSourceReloadCheck.Checking) {
            generation++
            checkJob?.cancel()
            result = ReaderSourceReloadCheck.NotChecked
        }
    }
    DisposableEffect(lifecycle, book.id, book.contentVersion, source, expected, applicable) {
        // Import already verified this source. Do not race a whole-file hash with the first page.
        var firstResume = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (firstResume) firstResume = false
                else if (currentPolicy != ReaderSourceReloadPolicy.MANUAL) latestRequest()
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            checkJob?.cancel()
        }
    }
    return ReaderSourceReloadDetection(policy, result, requestCheck)
}

@Composable
internal fun rememberReaderSourceReloadPolicy(): ReaderSourceReloadPolicy {
    val context = LocalContext.current.applicationContext
    val preferences = remember(context) { ReaderSourceReloadPolicyStore.preferences(context) }
    var policy by remember(preferences) { mutableStateOf(ReaderSourceReloadPolicyStore.read(context)) }
    DisposableEffect(preferences, context) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == "policy") policy = ReaderSourceReloadPolicyStore.read(context)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return policy
}

private suspend fun hashDocument(context: Context, source: String): String = withContext(Dispatchers.IO) {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    val coroutine = currentCoroutineContext()
    openDocumentStream(context, source).use { input ->
        while (true) {
            coroutine.ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    digest.digest().joinToString("") { "%02x".format(it) }
}
