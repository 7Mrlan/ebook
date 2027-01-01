package com.eyue.reader.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.IntOffset

/**
 * 界面连续性动画的全局时间参数（洛书 Android/Compose 版）。
 *
 * 这些值是全应用动效的唯一事实来源：底导航胶囊、模式切换、书架布局切换、搜索过滤、
 * 开书封面延续、面板展开共用同一套时长与曲线，对应 docs/interface-continuity-spec.md。
 * 手机端基线时长；桌面端按 2/3 缩放，本应用当前只有手机端，不另拆表。
 *
 * 减弱动效路径：复用现有 LocalAppMotionEnabled / LocalAppEinkMode 门控，规格换成 snap()，
 * 组件不要再自造时长。
 */
internal object MotionTokens {
    /** 快起慢收，展开 / 收起的标准曲线 cubic-bezier(.32,.72,0,1)。 */
    val EaseOutExpo: Easing = CubicBezierEasing(.32f, .72f, 0f, 1f)

    /** 同屏内部位移（重排、胶囊前缘）的缓动。 */
    val EaseInOut: Easing = CubicBezierEasing(.4f, 0f, .2f, 1f)

    /** 全屏展开 / 收起（开书、全屏面板）：450–700ms。 */
    const val FullscreenMs = 520

    /** 菜单与抽屉（底部面板、长按操作面板）：350–500ms。 */
    const val SheetMs = 400

    /** 选中胶囊滑动与落位：400–450ms。 */
    const val PillMs = 420

    /** 选中胶囊滑动途中最长处高度约压缩 15%。 */
    const val PillSquash = .15f

    /** 面板展开大半后，内部条目依次淡入的间隔：20–50ms。 */
    const val ItemStaggerMs = 25

    /** 系统开启减弱动态效果时只保留的短淡入淡出。 */
    const val ReducedMotionFadeMs = 150

    /** 搜索/过滤时结果集内条目淡入淡出：短于重排，避免 Spring 尾巴在快速输入时逐格抖动。 */
    const val FilterFadeMs = 220

    /** 全屏展开 / 收起规格。 */
    val expandFull: FiniteAnimationSpec<Float> = tween(FullscreenMs, easing = EaseOutExpo)

    /** 抽屉 / 半屏面板展开规格。 */
    val expandSheet: FiniteAnimationSpec<Float> = tween(SheetMs, easing = EaseOutExpo)

    /** 过滤结果集内条目进出场规格，同屏内部位移动画共用 ease-in-out。 */
    val itemFade: FiniteAnimationSpec<Float> = tween(FilterFadeMs, easing = EaseInOut)

    /** 选中胶囊滑动与伸展规格。 */
    val pill: FiniteAnimationSpec<Float> = tween(PillMs, easing = EaseOutExpo)

    /** 布局重排（FLIP）到位规格，同屏内部位移用 ease-in-out。 */
    val reflow: FiniteAnimationSpec<IntOffset> = tween(PillMs, easing = EaseInOut)
}

/** 压按反馈的弹簧；减弱动效下由调用方配合 reducedOr 退化。 */
internal val motionSpring: FiniteAnimationSpec<Float> = spring(dampingRatio = .75f, stiffness = 700f)

/** 减弱动效下统一退化为 snap 的方式。 */
internal fun <T> reducedOr(spec: FiniteAnimationSpec<T>, enabled: Boolean): FiniteAnimationSpec<T> =
    if (enabled) spec else snap()