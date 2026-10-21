# 阅读性能与交互第一批修复计划

> **For agentic workers:** Use subagent-driven-development for independent tasks and review each result. Keep shared ReaderScreen changes with the primary agent. Track completed steps below.

**Goal:** 固化所有审查与用户反馈，先消除章节无界驻留和位置整库写入，并处理导航生命周期、连续滚动热路径及“支持作者”入口。

**Architecture:** 维持 Kotlin/Compose 和现有按章排版。正文/样式限制到阅读窗口，远章滚动边界保持稳定；位置通过原子 sidecar 与结构快照合并。导航保存轻量页面状态，避免无意义的重新初始化。修复不削弱取消、事务或冲突保护。

**Tech Stack:** Kotlin 2.1.21、Compose、Coroutines、AtomicFile、JUnit/Robolectric。

## 1. 文档与基线

- [x] 保留完整审查到 `docs/performance/2026-10-20-baseline-review.md`。
- [x] 建立问题台账及项目 AGENTS.md 入口，加入 U1/U2/U3 和注释要求。
- [x] 核对干净业务代码基线：此前 `:app:testDebugUnitTest` 为 907 通过、3 跳过；不重复无关基线构建。

## 2. 章节驻留与滚动热路径

文件：`ReaderScreen.kt`、章节驻留策略新文件、相关 ReaderDocument/滚动交互测试。

- [x] 测试连续发布超过六章后远章正文/样式不再驻留，同时保留滚动块边界；回跳重新加载且位置正确。
- [x] 运行新增回归测试，确认旧逻辑失败。
- [x] 实现可见章/邻章驻留窗口，远章仍保留轻量块索引，正文回入按需加载；加所有权与稳定 item 边界注释。
- [x] 定位逐像素滚动导致的状态发布/索引重算，保留字符位置精度而合并无关界面与持久化工作。
- [x] 运行章节启动、滚动、模式切换、搜索定位、朗读跟随与选区相关回归。

## 3. 阅读位置独立存储

文件：`ReadingPositionStore.kt`、`LibraryRepository.kt`、`ReaderViewModel.kt`、位置/并发/编辑事务测试。

- [x] 在旧实现上证明只更新位置仍改写 library.json，覆盖后台新位置与旧结构快照交错。
- [x] 实现原子位置保存、统一 load 合并及结构操作的版本/失效规则，注释解释旧快照覆盖保护。
- [x] 验证删除、重新导入、还原、编辑迁移、flush 和进程重建；其他书结构文件不重写。

## 4. 导航与入口

文件：`EReadApp.kt`、`LibraryScreens.kt`、`SettingsPreferences.kt`、`InformationPages.kt`、已有导航测试。

- [x] 找到重新进入页面时状态和封面重建路径，建立可观察的生命周期/状态回归。
- [x] 采用轻量状态保存和必要缓存修复，不常驻所有重页面、不让隐藏页重复跑任务。
- [x] 移除支持作者入口及不可达捐赠 UI，更新现有契约测试，保留许可证和作者归属。

## 5. 集成与验证

- [x] 独立审查需求覆盖，再审查数据一致性/取消与界面生命周期风险。
- [x] 从 `app/` 执行相关筛选测试后执行 `./gradlew :app:testDebugUnitTest --console=plain`。
- [x] 有可用设备时测量快速切换、滚动帧时间；没有设备时明确记录未实测，不填写虚构 FPS。
- [x] 更新问题台账，保存测试摘要，清理无用临时文件；后续批次仍按台账顺序推进。
