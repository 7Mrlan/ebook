# 阅读背景与正文配色接入

日期：2026-10-25。开发分支：`develop`，起点 `6bb802e`。依据：[2026-10-23 配色调研](../research/2026-10-23-reader-palettes/README.md)。

## 实现范围

保留纯白、纸白的日间行为，新增羊皮、雾灰，将原护眼改为雾绿，并将夜间阅读正文统一为暖夜。六个选择三列两行，色样同时展示背景与正文色；自定义图片与导入操作另行排列。雾蓝、墨夜和清晰字色开关未加入。

- 羊皮：背景 `#ECE1CB`，正文 `#625135`，辅助文字 `#6E5B3F`。
- 雾绿：背景 `#D8E2D0`，正文 `#3C4839`，辅助文字 `#56614F`。
- 雾灰：背景 `#DCDCDC`，正文 `#404040`，辅助文字 `#5B5B5B`。
- 暖夜：背景 `#333333`，正文 `#B4ADA3`，辅助文字 `#A49D93`。

`ui/ReaderPalette.kt` 是统一色值入口。`ReaderScreen` 和 `EngineReaderScreen` 同时采用该入口，Readium 通过既有 `ReaderStyle` 的背景/文字参数应用到当前会话；加载动画、翻页底色与导航遮罩继续接收相同的背景/正文色，页眉页脚采用独立的不透明辅助字色。没有更改会话身份、取消、generation、位置恢复或翻页时序。

纯白仍为白底配当前应用皮肤正文色；纸白仍使用当前应用皮肤的背景和正文色。新四套成对色值与应用皮肤解耦。设置页的日间色样用当前皮肤的日间值生成，因此夜间打开面板不会将纸白色样画成深色。墨水屏继续使用黑白，辅助字也不透明。

## 夜间、图片与持久化

暖夜沿用现有全局 `nightMode`，不会用 `DARK` 覆盖当前日间背景；退出夜间可恢复之前的纸色或图片。保留阅读配置不保存/改变全局夜间模式的既有契约。

`ReaderBackground` 只追加 `PARCHMENT`、`GRAY`，旧枚举名和顺序保持。设置、配置与备份继续按 `.name` 字符串读写，因此无需改写 JSON 结构。原 `GREEN` 保存值直接呈现新的雾绿色对。旧 `DARK` 无 `nightMode` 的配置仍由原有读取逻辑迁移为 PAPER + nightMode。

夜间暂时隐藏图片背景，但路径仍保存在当前配置中，回日间会恢复。独立复审发现：若保持原导入完成逻辑，夜间新导入图片会提示已应用但仍被暖夜覆盖。本轮在原 `importBackground` 的设置更新中加 `nightMode=false`，与点击“图片”一致；仍在导入完成时读取最新 `profileSettings(selectedMode)`，不另建异步状态。

## 验证与剩余范围

已对照调研 JSON 核对四套主色。按 W3C sRGB 相对亮度公式重算正文对比度为 5.90、7.21、7.56、5.68:1；辅助文字分别为 5.01、4.88、4.95、4.71:1。都达到普通文字 AA 的 4.5:1。这是名义颜色计算，不是设备显示效果或舒适度测量。

独立只读复审检查了枚举/备份、配置与夜间往返、图片路径保留、Readium 样式传播及色样，发现的上述图片导入问题已修正。

构建验证命令（在 `app/`）：

```bash
./gradlew :app:compileDebugKotlin :app:lintVitalRelease :app:assembleRelease --console=plain
```

使用 Android Studio JBR 21.0.6、本机 Android SDK 和已有正式签名配置；不输出签名密钥。本轮不新增/恢复自有单测、设备测试或夹具。

最终代码（含复审后的图片导入修正）执行上述命令，结果为 `BUILD SUCCESSFUL in 2m 54s`，169 个任务中 29 个执行、140 个 up-to-date。Debug/Release Kotlin 编译与 `lintVitalRelease` 均通过。输出仍包含既有 AGP experimental 配置提示和 `ReaderViewModel` 两处空值操作告警；本轮不为消除既有提示扩大修改。完整本地输出在 Git 忽略的 `app/build/reader-palettes-validation.log`。

实际 APK 为 `app/app/build/outputs/apk/release/app-release.apk`，46,036,711 bytes。`aapt dump badging` 与 `output-metadata.json` 一致：`com.eyue.reader`，versionName `2.0.3`、versionCode `46`，沿用工程的本地默认版本；本轮未递增发布版本、复制覆盖历史 Release 或上传 GitHub。

`apksigner verify --verbose --print-certs` 通过，证书 SHA-256 为 `d725d104abff746179b854f5c4ab44427d141771e89f5eac799cf1b8f8aedee2`，与已存在的 `ERead-1.9.11-release.apk` 正式证书一致。`zipalign -c -P 16 4` 通过。APK SHA-256：`b4d1ed6bfbf10f538bac1c83b63dcba94d57dea0aac27a6fb28aa53b5b283329`。

未启动模拟器/实机。设备端仍需检查实际正文、细字重、六种选择、夜间往返、图片导入、不同应用皮肤以及页眉页脚和标注。PDF/漫画原始页面内容保持文档外观，不对扫描页面或原图重新染色。不据此承诺帧率、内存或提速。
