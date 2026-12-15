# ebook 开发约定

## 项目事实

- 后续开发仓库为 `7Mrlan/ebook`，`origin` 指向该仓库；`upstream` 保留 `byonesheart/ERead`。
- 主仓库已公开，源码以 GPL-3.0 发布；不在 APK 中嵌入 GitHub Token。应用内更新读取公开镜像仓库 `7Mrlan/luoshu-release`：`update.json` 在其默认分支，安装包为同仓库 Release 附件。镜像仓库只承载发布产物，不放源码；发布工作流需要 `LUOSHU_MIRROR_TOKEN` 才能写入镜像。
- 安装默认交给系统 PackageInstaller 由用户确认；设备装有并授权 Shizuku 时，改由 ADB shell 身份静默安装并自动重启应用，任何失败都回退到系统确认。普通应用无法绕过系统确认，不要试图移除回退路径。
- Android Gradle 根目录为 `app/`，应用模块为 `app/app/`。Windows 目前只有交接资料。
- 自洛书3.0.0起安装包applicationId为 `com.luoshu.reader`，与旧 `com.eyue.reader` 可并存；源码namespace保持旧值，新旧本地数据不自动迁移。
- 性能与质量问题的持久记录入口为 [docs/performance/README.md](docs/performance/README.md)。开始相关任务前先读问题台账，完成后更新状态、验证证据和剩余限制。
- `design/` 可能由用户或其他任务维护；没有当前授权时不要改动、删除或提交其中内容。

## 修改约束

- 后续开发和源码修改只在 `develop` 分支进行，开始修改前必须确认分支。其他分支已有的开发改动须完整合回 `develop`，并保护同一工作区中其他任务的未提交改动。

- 性能结论须区分源码证据、自动化验证与设备实测。没有测量时不承诺 FPS、内存峰值或提速百分比。
- 修改缓存、失效规则、位置合并或异步状态时，注释解释为什么需要此约束、谁持有数据、何时失效；不添加逐行复述代码的注释。
- 保留取消、generation 防过期、AtomicFile 事务、云端锁后新鲜度与冲突授权保护。
- 可逆的小界面删改不写复述实现的测试；数据一致性、生命周期与复杂交互采用有意义的回归测试。
- 界面连续性动画（导航/展开/重排/选中态）遵循 [docs/interface-continuity-spec.md](docs/interface-continuity-spec.md)；时长与曲线唯一来源为 `app/app/src/main/java/com/eyue/reader/ui/MotionTokens.kt`，不另写时长，减弱动效统一退化为 snap。

## 验证

当前架构调整阶段按用户要求移除了自有单测、设备测试、测试夹具和测试脚本，不默认重建旧测试。验证从 `app/` 执行 `./gradlew :app:compileDebugKotlin :app:lintVitalRelease :app:assembleRelease --console=plain`；发布还须核验实际 APK、正式签名与版本信息。CI 使用 JDK 21，需要 Android SDK 37（platform 37.0）、NDK 27.1.12297006 和 CMake 3.22.1。依赖集中在 `app/gradle/libs.versions.toml`，AGP 9 使用内置 Kotlin。`docs/performance/` 中的历史测试数字仅为历史证据，不能用来声称新改动通过。

设备端交互与帧率验收单独记录；Robolectric 测试不能代替真机帧时间或堆驻留测量。


## 设备验收分工

设备端视觉、交互与性能验收由设计者按 `docs/performance/2026-10-23-modern-engines.md` 执行。Agent 默认不启动模拟器/实机、不截图录屏或采集帧率；仅在用户主动要求时执行。构建、签名、静态检查和必要代码回归仍需如实验证，未完成的设备验收不得标为通过。
