# 滚动穿模与主题交互修复

收尾日期：2026-10-23；实现与全量测试：2026-10-22。基于 `81da02c`，分支 `codex/fix-theme-interactions`。先探索及复现，再按[计划](../superpowers/plans/2026-10-22-theme-interaction-fixes.md)修改，最后独立对抗性审查。未改 `design/`、云端协议、位置事务或备份缓存。

## 根因和修改

1. 首页滚动内容包含独立 graphics layer 的封面，根 Column 在固定顶部模式栏之后没有明确的子页面裁剪所有者。实际复现“漫画 → 小说 → 上滑”：封面画到了模式栏上。主内容现在有独立 `weight(1f)` 裁剪 viewport，Scaffold 内容边界也裁剪，保护顶部与底部导航；保存位置和封面缓存所有权不变。
2. 点阵模式选择器和底部导航将时间刻意压成 6 档，主题揭幕只有 12 档。这会在设备未超时的情况下也出现可见停顿。现在指示器使用连续 easing 和 graphicsLayer 位移，不逐帧重新放置控件；像素风格保留在图形中。揭幕改为最多 32 行连续阶梯路径，复用 Path，一帧只绘制一次截图，不逐帧排序或分配 bitmap。
3. 旧主题截图原本会继续遮住下一次操作。新输入立即移除旧画面，尚未完成捕获时也只提交最后待定选择一次；迟到捕获由 generation 拒绝。根路由、同模式开书/退出和设置子页语义导航也会收起旧画面，系统禁动画会保留选择，真正 disposal 才丢弃未提交请求。捕获串行门、截图尺寸上限和渲染线程 bitmap 生命周期约束保留。

## 回归与审查

旧版模式/导航动画采样只有 7/6 个不同位置；新测试在 16ms 时钟步长下要求超过 10 个连续位置，揭幕要求超过 18 种中间绘制结果且页面内容不随进度重组。新增回归也覆盖快速反向、RTL、无动画、阻塞捕获、新输入清图、关闭动画保留选择和设置语义导航。

裁剪验证使用真实 Compose View 绘制，检查顶部区域没有封面像素且封面仍在自己的可见区域内。负对照仅移除内层 viewport 裁剪、保留外层裁剪，同一断言失败：**8610 个封面像素进入顶部区域**；恢复后通过。见[负对照结果](artifacts/interaction-fix/clip-negative-control.json)。Robolectric 部分 region-decoder 后端会将纯色 PNG 解成黑色，所以测试采样真实解码输出作为 marker；阳性采样限定在封面 bounds 内，没有仅判断背景色或隐藏封面来通过测试。

独立审查发现并关闭：非触摸同模式开书/退出及设置子页未清旧帧（P2）；运行中关闭系统动画会丢弃待定选择（既有边界）。两项均先观察新增测试失败再修复，复审未发现新的交付阻断问题。审查者只读源码，没有代替主 Agent 执行设备测量。

完整命令（JBR 21、SDK 35）：

```sh
cd app
./gradlew :app:testDebugUnitTest :app:assembleDebug --offline --console=plain
```

**135 套件、1004 用例：1001 通过、3 个可选 MOBI 语料测试跳过，0 失败、0 错误。** 见[摘要](artifacts/interaction-fix/unit-summary.json)。本批新增 10 个用例；原有导航位置、书架、云端、阅读及生命周期回归通过。源码 `git diff --check` 通过。

## 设备与采样边界

API 36 / arm64 Pixel 9a AVD，1080×2424，SwiftShader 软件图形，Debug 构建。三套主题实际执行模式切换、滚动和导航；覆盖安装未清除数据。截图：[修复前](artifacts/interaction-fix/before-scroll.png)、[清简修复后](artifacts/interaction-fix/after-scroll-editorial.png)、[软糖修复后](artifacts/interaction-fix/after-scroll-toon.png)、[点阵修复后](artifacts/interaction-fix/after-scroll-pixel.png)。运行时错误日志为空。

为避免构建/全量测试占用宿主机干扰采样，另在隔离目录构建 `81da02c`，待构建和测试结束后顺序覆盖安装旧、新 APK。每套皮肤先暖起阅读/书架/设置及两种模式，再执行 8 次模式点击与 9 次底部导航，操作间隔 220ms；同一模拟器、同一书库，不清数据。记录来自 [before-metrics.json](artifacts/interaction-fix/before-metrics.json) 与 [after-metrics.json](artifacts/interaction-fix/after-metrics.json)，原始 gfxinfo 同目录。

- 清简旧/新：289/292 帧，45/29 janky；中位数均 26ms，P95 均 69ms。
- 软糖旧/新：256/253 帧，84/97 janky；中位数 36/42ms，P95 81/77ms。
- 点阵旧/新：271/263 帧，70/74 janky；中位数 32/34ms，P95 65/69ms。

该单轮软件模拟器数据**没有证明所有主题帧率提高或达到流畅目标**。已验证的是绘制越界被关闭、人工分档被移除、旧画面不再遮住新操作，且无逐帧页面重组；实际 Release 真机帧时间、硬件 PixelCopy 和长期内存仍需测量。F4/F6/F7/F8 等既有问题状态不因本次 UI 修复改变。
