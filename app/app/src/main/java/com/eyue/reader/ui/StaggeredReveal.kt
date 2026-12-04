package com.eyue.reader.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * 面板内容条目的级联进入（spec 模式 f）：展开时条目按 ~25ms 间隔依次淡入并轻微上移，
 * 而不是整块同时闪入。
 *
 * 级联由面板内容组合后的固定延迟驱动（order × ItemStaggerMs + 220ms 淡入），与 ModalBottomSheet
 * 自带的底部滑入并行——M3 的 SheetState 只有内部 offset 进度（getOffset$material3，不对外），
 * 规格要求的"面板展开大半后依次披露"在做不到读取真实进度时不强求同步，两级动画时长接近
 * （SheetMs=400 滑入 vs N×25+220ms 披露），视觉上符合"展开时逐行进入"。
 *
 * 约束：
 * - 只作用于面板内容披露这一帧序列：order 在面板生命周期内稳定（条件行由打开瞬间的外部参数
 *   决定），动画只跑一次，后续重组不再触发。
 * - 位移/alpha 都走 graphicsLayer，不触发布局。
 * - 减弱动效 / 墨水屏下直接渲染原样（不闪不位移）。
 * - 不是行的常态包装，不要用它包会被反复重组/重 key 的普通列表项。
 * - 必须作为 Column 的直接子项使用：graphicsLayer 的位移是绘制层偏移，不占布局空间。
 *   多个子项叠在同一个 Box 里（原先 Box 的实现）时它们的布局位置完全重合，位移只能
 *   稍微分开一点，文字就会压在一起——导入面板标题与副标题重叠即由此而来。
 */
@Composable
internal fun StaggeredReveal(
    order: Int,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!(LocalAppMotionEnabled.current && !LocalAppEinkMode.current)) {
        Column(modifier) { content() }
        return
    }
    val progress = remember { Animatable(0f) }
    val risePx = with(LocalDensity.current) { 6.dp.toPx() }
    LaunchedEffect(order) {
        // 固定延迟按条目序号错开；ItemStaggerMs=25，条目多的面板总披露 ≈200ms+220ms，仍在
        // 面板滑入（400ms）窗口内完成。order 是编译期稳定的序号输入，进 effect 一次即终态。
        delay(order * MotionTokens.ItemStaggerMs.toLong())
        progress.animateTo(1f, MotionTokens.itemFade)
    }
    Column(modifier.graphicsLayer {
        val p = progress.value.coerceIn(0f, 1f)
        alpha = p
        translationY = risePx * (1f - p)
    }) { content() }
}