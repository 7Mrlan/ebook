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

    /** 退场缓动（ease-in）：浮层离场更快、不回弹。取自 kubai-design-tips 第 027 期 1c / 2j。 */
    val EaseIn: Easing = CubicBezierEasing(.4f, 0f, 1f, 1f)

    /**
     * 弹性入场的默认快起慢收曲线 cubic-bezier(.22,1,.36,1)，无过冲：气泡、工具条、面板内容
     * 的进场用它（第 027 期 1c 的默认曲线，2e / 2f / 2g / 2j 均取此值）。
     */
    val EaseOutQuint: Easing = CubicBezierEasing(.22f, 1f, .36f, 1f)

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

    /**
     * 居中对话框 / 弹层的透明度窗口。027 第 2c 节：opacity 80ms ease-out，先走完透明度，
     * 元素先「全亮」再落位；位移部分走 `overlayIn` 弹簧（约 180ms）。
     */
    const val OverlayFadeMs = 80

    /** 居中对话框 / 弹层进场的起始缩放。027 第 2c 节：scale(0.94)。 */
    const val OverlayEnterScale = .94f

    /** 居中对话框 / 弹层进场的起始下移（dp）。027 第 2c 节：translateY(8px)，调用方转 `.dp`。 */
    const val OverlayEnterOffsetDp = 8

    /** 气泡 / tooltip 的透明度窗口。027 第 2f 节：opacity 100ms，先于位移结束。 */
    const val PopupFadeMs = 100

    /**
     * 气泡 / tooltip 从锚点弹出的位移与缩放时长。027 第 2e、2f 节：140ms，无回弹
     * （选区工具条在同节里也是「无过冲」的浮层）。
     */
    const val PopupEnterMs = 140

    /** 气泡 / tooltip 进场的起始缩放。027 第 2e、2f 节：scale(0.97)。 */
    const val PopupEnterScale = .97f

    /** 气泡 / tooltip 朝锚点方向的起始位移（dp）。027 第 2e、2f 节：4px，调用方转 `.dp`。 */
    const val PopupEnterOffsetDp = 4

    /**
     * 点图放大的媒体预览进场起始缩放。027 第 2d 节：scale(0.78)，以预览区中心为原点放大到 1；
     * 只作用于图片本身，底层正文不缩放、不模糊。时长取 [overlayIn]，淡入 [overlayFade]，
     * 退场 [overlayOut]。
     */
    const val MediaEnterScale = .78f

    /**
     * 浮层退场的统一时长（居中对话框、气泡、选区工具条）。027 第 1c 节：离场更短、
     * 约 140–160ms、ease-in、不回弹，这里取 140ms。
     */
    const val DismissMs = 140

    /** 面板 / 页面内容切换时新内容的进场时长。027 第 2j 节：240ms。 */
    const val PanelSwapInMs = 240

    /** 面板 / 页面内容切换时旧内容的退场时长。027 第 2j 节：120ms。 */
    const val PanelSwapOutMs = 120

    /**
     * 选区胶囊内动作按钮的级联间隔。027 第 1e 节：内容滞后容器 20–30ms、列表条目相隔
     * 20–40ms；沿用选区工具条现行的 26ms，与 [ItemStaggerMs] 分开，便于单独调。
     */
    const val SelectionStaggerMs = 26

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

    /**
     * 居中对话框 / 弹层的进场规格：从 [OverlayEnterScale] + [OverlayEnterOffsetDp] 弹性落位。
     * 027 第 2c 节：阻尼比约 0.68（约 5% 过冲）、约 180ms 落位，所以用弹簧而不是 tween。
     */
    val overlayIn: FiniteAnimationSpec<Float> = spring(dampingRatio = .68f, stiffness = 1500f)

    /**
     * 居中对话框 / 弹层的透明度规格：80ms ease-out，先于位移走完，元素先全亮再落位
     * （027 第 2c 节）。
     */
    val overlayFade: FiniteAnimationSpec<Float> = tween(OverlayFadeMs, easing = EaseOutQuint)

    /**
     * 居中对话框 / 弹层的退场规格：140ms ease-in 淡出，比进场更快且不回弹
     * （027 第 1c 节的离场时长与曲线）。
     */
    val overlayOut: FiniteAnimationSpec<Float> = tween(DismissMs, easing = EaseIn)

    /**
     * 气泡 / tooltip 从锚点弹出的进场规格：从 [PopupEnterScale] + 朝锚点 [PopupEnterOffsetDp]
     * 落位，140ms 无回弹（027 第 2e 节的文本工具条与 2f 节的 tooltip 同值）。
     */
    val popupIn: FiniteAnimationSpec<Float> = tween(PopupEnterMs, easing = EaseOutQuint)

    /** 气泡 / tooltip 的透明度规格：100ms ease-out，先于位移走完（027 第 2f 节）。 */
    val popupFade: FiniteAnimationSpec<Float> = tween(PopupFadeMs, easing = EaseOutQuint)

    /** 气泡 / tooltip 的退场规格：与对话框同一条 140ms ease-in 淡出，不回弹（027 第 1c 节）。 */
    val popupOut: FiniteAnimationSpec<Float> = tween(DismissMs, easing = EaseIn)

    /**
     * 面板 / 页面内容切换时新内容的进场规格：240ms cubic-bezier(.22,1,.36,1)（027 第 2j 节）。
     * 只描述「进入的那一层」，旧内容的离场走 [panelSwapOut]。
     */
    val panelSwapIn: FiniteAnimationSpec<Float> = tween(PanelSwapInMs, easing = EaseOutQuint)

    /** 面板 / 页面内容切换时旧内容的退场规格：120ms ease-in 淡出（027 第 2j 节）。 */
    val panelSwapOut: FiniteAnimationSpec<Float> = tween(PanelSwapOutMs, easing = EaseIn)

    /** 同上两条的 IntOffset 版本：给 slideInHorizontally / slideOutHorizontally 这类位移用。 */
    val panelSwapInOffset: FiniteAnimationSpec<IntOffset> = tween(PanelSwapInMs, easing = EaseOutQuint)

    /** 同上：旧内容位移退场，120ms ease-in。 */
    val panelSwapOutOffset: FiniteAnimationSpec<IntOffset> = tween(PanelSwapOutMs, easing = EaseIn)

    /**
     * 选区胶囊（选区工具条）整体进场规格：140ms cubic-bezier(.22,1,.36,1)，无回弹
     * （027 第 2e 节“文本工具条无过冲”；原先的 spring(.62,900) 会过冲，和该节相悖）。
     */
    val selectionIn: FiniteAnimationSpec<Float> = tween(PopupEnterMs, easing = EaseOutQuint)

    /**
     * 选区胶囊内动作按钮的逐个进场规格：收编 ReaderSelectionSheet 手写的
     * spring(0.7f, 1200f)，按 [SelectionStaggerMs] 级联启动。
     */
    val selectionItem: FiniteAnimationSpec<Float> = spring(dampingRatio = .7f, stiffness = 1200f)

    /** 选区胶囊退场规格：140ms ease-in 淡出，不回弹（027 第 1c 节的离场时长与曲线）。 */
    val selectionOut: FiniteAnimationSpec<Float> = tween(DismissMs, easing = EaseIn)
}

/** 压按反馈的弹簧；减弱动效下由调用方配合 reducedOr 退化。 */
internal val motionSpring: FiniteAnimationSpec<Float> = spring(dampingRatio = .75f, stiffness = 700f)

/** 减弱动效下统一退化为 snap 的方式。 */
internal fun <T> reducedOr(spec: FiniteAnimationSpec<T>, enabled: Boolean): FiniteAnimationSpec<T> =
    if (enabled) spec else snap()