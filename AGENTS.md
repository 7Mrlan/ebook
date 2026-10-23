# ebook 开发约定

## 项目事实

- 后续开发仓库为 `7Mrlan/ebook`，`origin` 指向该仓库；`upstream` 保留 `byonesheart/ERead`。
- Android Gradle 根目录为 `app/`，应用模块为 `app/app/`。Windows 目前只有交接资料。
- 性能与质量问题的持久记录入口为 [docs/performance/README.md](docs/performance/README.md)。开始相关任务前先读问题台账，完成后更新状态、验证证据和剩余限制。
- `design/` 可能由用户或其他任务维护；没有当前授权时不要改动、删除或提交其中内容。

## 修改约束

- 每项修复动手前先复核当前代码：问题是否仍存在、台账方案是否仍适用、是否有更简单或更可靠的方案；将证据与最终选择记录到对应批次文档。历史问题描述不能代替当前验证。
- 性能结论须区分源码证据、自动化验证与设备实测。没有测量时不承诺 FPS、内存峰值或提速百分比。
- 修改缓存、失效规则、位置合并或异步状态时，注释解释为什么需要此约束、谁持有数据、何时失效；不添加逐行复述代码的注释。
- 保留取消、generation 防过期、AtomicFile 事务、云端锁后新鲜度与冲突授权保护。
- 可逆的小界面删改不写复述实现的测试；数据一致性、生命周期与复杂交互采用有意义的回归测试。

## 验证

当前用户安排：各批次做代码对抗性审查与直接相关的定向回归；实机验收由用户执行。台账中的修改全部完成后，等用户明确要求再运行全量测试，不自动重复全套或启动设备测试。

从 `app/` 执行 `./gradlew :app:testDebugUnitTest --console=plain`。需要 JDK 17+ 与 Android SDK 35；本机可使用 Android Studio 内的 JBR 21。历史基线为 122 个套件、910 个用例，907 通过、3 个可选真实 MOBI 语料测试跳过；后续结果以 `docs/performance/` 对应批次记录及 `app/app/build/test-results/testDebugUnitTest/` 为准，不能沿用历史数字声称新改动通过。

设备端交互与帧率验收单独记录；Robolectric 测试不能代替真机帧时间或堆驻留测量。
