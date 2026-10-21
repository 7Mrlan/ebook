# Android 原生主题与交互验收

日期：2026-10-21。分支：`codex/native-themes`，基于第一批性能修复 `0661e04`。本次修改实际 Android Compose 界面，未修改 `design/` 参考稿，也未添加运行时依赖。

## 已实现的行为

- **清简**：冷瓷白、深墨色与云杉绿；普通界面标题收敛到 17–20sp，封面和真实阅读进度承担视觉重点。书籍原封面、阅读正文的字体／背景偏好保留。
- **软糖**：浅紫纸面、绿色、少量粉色与黄色；圆润图标、偏移描边、带表情的进度游标和柔和弹性。
- **点阵**：冷灰蓝纸面、紫色与薄荷绿；阶梯形图标、方形装帧和分段进度。每套均有独立深色配色；设置入口持久保存选择。
- 小说／漫画使用同一块滑动选中背景，固定图标尺寸与图文居中。底部三项导航保留原结构，选中标记连续移动，只组合当前页面。
- 阅读进度沿用 Material 原生手势、无障碍与键盘语义，触摸区域 56dp；拖动显示草稿百分比，松手才调用原有定位逻辑。首页只读进度显示刻度和当前位置。
- 书签使用真实标记状态与短回弹；封面轻按反馈不引入后台循环。清简转场为旋转八边光圈，软糖为椭圆展开，点阵为按点击距离排序的像素揭幕。
- 设置子页面各自保存滚动位置，避免新增主题选项后将首页偏移带进较短的子页面，隐藏首项操作。
- 保留导入、书架筛选、批量选择、上传／下载、删除确认、云端配置与恢复入口。第一批已移除的“支持作者”没有恢复。

## 源码边界与资源约束

主题集中在 `ui/AppTheme.kt`；控件为 `AppIcons.kt`、`LibraryModeSwitch.kt`、`AppNavigationBar.kt`、`ThemedProgress.kt` 与 `QuickBookmarkAction.kt`。主题转场由 `AppThemeMotion.kt` 和 `AppMotionPolicy.kt` 管理，设置预览由 `AppSkinSelector.kt` 提供。

`LibraryState.appSkin` 是新增的可选字段，旧文件或未知值回退到 `EDITORIAL`。读入旧文件不会为了补字段立即重写。皮肤不覆盖每种阅读模式的字体、正文背景和夜间设置；进度仍归独立 AtomicFile sidecar 所有。皮肤保存与较新进度合并有回归覆盖，未改云端锁、冲突授权、generation 或取消契约。

只有显式外观操作请求旧画面截图，普通导航不截图。旧画面长边最多 1024px，每张 ARGB_8888 图最多 4MiB；PixelCopy 的不可取消阶段使用互斥门串行化，过期请求不提交主题。这里是**单张截图上限**，不是进程总内存或峰值承诺。动画完成释放已展示画面的引用，避免手工回收仍可能由渲染线程引用的像素；未展示的画面可回收。

新界面正常绘制，旧画面仅作为遮罩覆盖，不保留第二套页面组合。动画值在绘制阶段读取；像素顺序预计算、路径复用；向量图标按皮肤缓存。没有持续闪烁、模糊滤镜或后台动画。墨水屏强制单色基础皮肤并停用装饰动画，保留用户实际皮肤选择；系统动画缩放为 0 时同样静态切换。截图失败时直接应用主题。

## 自动化验证

使用 Android Studio JBR 21、Android SDK 35，在 `app/` 执行：

```sh
env JAVA_HOME='/Applications/Android Studio.app/Contents/jbr/Contents/Home' ANDROID_HOME='/Users/lanwenxing/Library/Android/sdk' ./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain
```

最终集成运行结果：**131 个套件、952 个用例，949 通过、0 失败、0 错误、3 个可选真实 MOBI 语料测试跳过**。摘要见 [unit-summary.json](artifacts/native-themes/unit-summary.json)。测试包括旧库兼容、三套皮肤往返保存、主题与进度独立性、无动画策略、截图尺寸边界、快速主题请求串行与过期保护、控件选择语义、拖动不提前定位和禁用控件行为。

首轮集成暴露了设置滚动位置复用导致的 4 个既有测试失败；修复目的地状态所有权后，完整测试通过，未放宽断言。基线命令曾使用 Gradle 已有结果；上述最终集成测试在改动后实际执行，未把历史基线当成新测量。自检完成 `git diff --check`。独立复审工作因额度不可用未完成，不声称经过独立 Agent 复审。

Debug APK 已生成并通过覆盖安装验证，未清空应用数据。包名、版本号沿用项目配置，APK SHA-256：`67c5f04148b4f8bc285cd90837d777cccaf6e242e248de72dadaa07f7cf28caa`。

## 模拟器交互验证

环境：Pixel 9a AVD，Android API 36 / arm64，1080×2424，density 420，2048MiB，SwiftShader / ANGLE 软件渲染。仅使用测试 AVD 示例内容，不代表用户手机的数据量。

- 三套浅色皮肤切换，点阵深色、重启保留选择通过。真实原生录屏见 [theme-transitions.mp4](artifacts/native-themes/theme-transitions.mp4)。
- 快速发送 6 次皮肤选择，最终存储为最后选择 `EDITORIAL`；连续 18 次底部导航往返后进程正常，AndroidRuntime 错误日志为空。
- 小说／漫画实际切换，示例《雨后的旧书店》《小云的散步》正确显示；退出设置和返回阅读正常。
- 小说原生进度条定位至 63%／第四章“一盏晚灯”，添加书签、退出阅读、切换皮肤后恢复位置通过。
- 书架全选后真实“上传或下载／删除／取消”操作可见；未配置网盘时点击转入设置并提示配置，WebDAV 子页和恢复入口正常。本次未配置外部账户，因此不声称完成了远端实际传输验收。
- 点阵下启用墨水屏为单色，退出后仍保留点阵；系统动画缩放为 0 时主题操作正常，测试后恢复原系统设置（`null`／默认）。

实际截图：[清简首页](artifacts/native-themes/home-editorial.png)、[软糖首页](artifacts/native-themes/home-toon.png)、[点阵首页](artifacts/native-themes/home-pixel.png)、[漫画模式](artifacts/native-themes/comic-editorial.png)、[深色模式](artifacts/native-themes/pixel-dark.png)、[墨水屏](artifacts/native-themes/pixel-eink.png)、[批量操作](artifacts/native-themes/shelf-batch-transfer.png)、[书签与进度](artifacts/native-themes/reader-toon-progress-bookmark.png)。

## 性能采样及剩余限制

保留原始 [gfxinfo](artifacts/native-themes/gfxinfo-stress.txt)、[采样前内存](artifacts/native-themes/meminfo-before-stress.txt)、[采样后内存](artifacts/native-themes/meminfo-after-stress.txt) 和 [运行时错误日志](artifacts/native-themes/android-runtime-errors.txt)。本次 Debug＋软件渲染模拟器的压力片段共 103 帧，49 帧被标为 janky，帧时间中位数 42ms、P95 105ms。此环境下不能据此认定达到流畅目标，也不能外推手机 FPS。末次内存采样总 PSS 178935KiB，仅为当时单点，不证明峰值或无泄漏。

源码已经约束截图尺寸、并发、组合数量与绘制热路径，自动化和模拟器已验证功能行为；**真机 Release 的帧时间、长时间堆驻留和大书库负载尚未测量**。F1/U1/U2 的设备性能验收及 F3–F8 的原有待办状态不由本次主题工作关闭。
