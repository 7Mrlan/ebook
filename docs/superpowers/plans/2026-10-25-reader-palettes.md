# 阅读背景与正文配色 Implementation Plan

> **For agentic workers:** 在当前 `develop` 分支依次执行；用户已要求完成，无需另选执行方式。遵守项目不重建旧测试的验证约定。

**Goal:** 保留纯白、纸白，接入已确认的羊皮、雾绿、雾灰、暖夜完整色对。

**Architecture:** 在 UI 层集中解析 `ReaderSettings`、应用主题与墨水屏模式，旧正文和现代引擎共用。`GREEN` 保持持久化名称，增加 `PARCHMENT`、`GRAY`；暖夜继续使用全局夜间状态，不覆盖日间背景或改变“阅读配置不保存全局夜间模式”的契约。

**Tech Stack:** Kotlin、Jetpack Compose、Readium、Android Gradle Plugin 9。

## 1. 配色定义

- [x] 修改 `app/app/src/main/java/com/eyue/reader/data/Models.kt`，保留旧枚举名称并增加 `PARCHMENT`、`GRAY`。
- [x] 新增 `app/app/src/main/java/com/eyue/reader/ui/ReaderPalette.kt`：集中定义背景、正文、辅助文字。羊皮 `#ECE1CB/#625135`，雾绿 `#D8E2D0/#3C4839`，雾灰 `#DCDCDC/#404040`，暖夜 `#333333/#B4ADA3`。辅助字色独立检查普通文字对比度；墨水屏继续黑白。
- [x] 纯白继续白底加应用主题字色；纸白继续应用主题色对。图片导入与原有备份字符串序列化保持兼容。本轮不加入清晰字色开关、雾蓝或墨夜。

## 2. 接入阅读与选择界面

- [x] 修改 `ui/EngineReaderScreen.kt`、`ui/ReaderScreen.kt`，使用统一色对供正文、加载页、翻页背景、页眉页脚使用。Readium 已通过 `ReaderStyle` 成对传递颜色，不改会话生命周期或导航行为。
- [x] 修改 `ui/ReaderInterfaceSettings.kt`：六套色样三列两行；图片选择与导入另行排列。点击暖夜仅开启夜间，保留原日间背景；点击日间色样关闭夜间。
- [x] 修改 `ui/ReaderThemeProfiles.kt` 配置色样，统一新背景色值，配置选择继续不改变全局夜间模式。

## 3. 验证与记录

- [x] 对照调研 JSON 核对四套色值，检查六种选择、旧枚举、夜间往返和墨水屏源码路径。
- [x] 从 `app/` 执行 `./gradlew :app:compileDebugKotlin :app:lintVitalRelease :app:assembleRelease --console=plain`，使用 Android Studio JBR 和本机 SDK，显式提供现有正式签名配置路径，不输出密钥内容。
- [x] 核验实际 APK 的版本、签名与 SHA-256；构建不等于发布，不上传 Release。
- [x] 独立代码复审；更新 `docs/performance/README.md` 与批次记录，明确设备视觉由设计者验收。
