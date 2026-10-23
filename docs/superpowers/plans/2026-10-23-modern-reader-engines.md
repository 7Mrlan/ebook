# E阅现代阅读引擎实施计划

**目标：** 按用户已确定的版本和格式方案迁移，保留应用身份、签名、原文件、旧阅读记录与云备份边界。

**架构：** 导入先暂存并计算身份，再由格式 Adapter 解析，书架成功提交后才转交资源所有权。ReaderSession 保留格式专属定位；第三方类型限于 Adapter。Compose 由会话身份持有引擎，设置只更新控制器，不重新开书。

**技术栈：** AGP 9.4.0、Gradle 9.6.0、Kotlin 2.4.21、Compose BOM 2026.09.00、SDK 37、Java 17、Readium 3.4.0、libmobi 0.12、AndroidX PDF beta01。

用户已明确要求直接实施；不再进行选型或设计审批。按以下顺序推进，每阶段先通过编译再启用下阶段。

- [ ] 构建：集中 `app/gradle/libs.versions.toml`，移除旧 Android Kotlin 插件和 R8 补丁，迁移 compilerOptions、desugaring、SDK。核对 Kotlin 编译器解析结果；审查 target 37 对 SAF、LAN、后台服务、返回与窗口的影响。
- [ ] 基础：统一暂存、SHA-256、失败/取消清理、重复识别、错误分类；保留现有书架 AtomicFile 与 generation 规则。格式位置带版本序列化，旧字段完整保留。
- [ ] EPUB：独立 Readium Adapter 持有 Publication、State/Controller，接入 Reflowable/Fixed Compose；目录、样式、定位、交互与生命周期回归。
- [ ] TXT：流式严格解码与章节落盘，有界内存；复用现有按章分页和驻留策略。覆盖中文、UTF-8/GB18030/UTF-16、无标题大章和取消。
- [ ] MOBI：独立 NDK/JNI 模块固定 libmobi 0.12，原文件保留，重建合法 EPUB 并交给 Readium；覆盖格式差异、资源、加密拒绝和释放。
- [ ] PDF：独立官方 Compose Adapter，打开、密码、搜索、选区、导航、状态恢复；OCR 默认关闭，旧批注保留。
- [ ] 迁移：适配 UI/VM 导航、批注、TTS/AI、云备份位置与资源；不能精确迁移的记录保留并提示。
- [ ] 验收：相关单测、完整单测、Debug/Release 构建和 lint；合法标准资源；设备测试据实记录，导入/开书/翻页/内存/缓存与旧引擎按同条件比较。

验证命令从 `app/` 执行 `./gradlew :app:testDebugUnitTest --console=plain`。配置、身份和缓存失效采用有意义的回归；小型 UI 改动不写重复实现的测试。性能记录入口为 `docs/performance/README.md`。不改 `design/`，不读取或输出签名秘密。
