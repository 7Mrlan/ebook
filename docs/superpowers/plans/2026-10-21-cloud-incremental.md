# 云备份增量计算第二批计划

> **For agentic workers:** Use subagent-driven-development for F3 and F5 in independent file scopes, then review and verify the combined result. The primary agent owns documentation and integration.

**Goal:** 在原生主题提交 `af9048b` 之上，减少单书进度变化引起的全书架重算，以及仅同步记录时对可信未变资源的重复读取。

**Architecture:** UI 使用按书依赖及有效期约束的指纹索引，Worker 和明确上传继续使用原 fresh 算法。上传资源采用每书、每账号隔离的本地摘要快照，强来源 token 不可靠时完整读取。缓存不授权跳过远端 manifest、ZIP 内容比对、取消或冲突保护。

**Tech Stack:** Kotlin、Coroutines、AtomicFile、Android Os.stat、JUnit/Robolectric，沿用当前 WebDAV 协议。

## 0. 界面基线

- [x] 确认原生主题已经本地提交为 `af9048b`，没有新的已跟踪界面改动。
- [x] 复核构建后推送 `codex/native-themes`。此次基线命令复用已有测试结果，不算改动后的新测试执行。
- [x] 从界面提交建立 `fix/cloud-backup-incremental`；未跟踪 `design/` 保持原状。

## 1. F3：按书复用 UI 指纹

文件：`data/CloudBackupFingerprintIndex.kt`、`ReaderViewModel.kt`、必要的 `CloudBackupAutomation.kt` 小型接入与专属测试。

- [x] 新增编译可执行的计数回归，在旧全量路径确认单书进度导致其他书重算。
- [x] 按规范化 Book、该书排序标注、对应模式 ReaderSettings、所属分组缓存最终指纹；标注/分组按列表引用变化建索引。
- [x] 使用候选扫描：IO 构造结果，快照/账号/force epoch 仍匹配时才提交；取消、异常和过期任务不刷新条目与 TTL。
- [x] 30 秒 TTL 只在下一次观察时检查，前台恢复/账号变化强制重验；不增加后台轮询。Worker、上传和清理的原 fresh 调用不缓存。
- [x] 验证仅目标书重算，无关时长/皮肤/时间字段零重算，设置按模式失效，标注/角色/分组/删除与重新添加正确；对照 fresh 输出与真实文件 size/mtime 变化。

范围说明：保留 `records-v2` 文件集合、属性检查和序列化语义。本批不顺带补齐既有遗漏路径或让 content URI 获得新的完整内容探测能力，也不宣称旧算法能识别相同大小与 mtime 的替换。

## 2. F5：可信资源摘要复用

文件：`data/cloud/CloudBackupService.kt`、`CloudBookIdentity.kt`、摘要缓存与资源访问小型新文件、专属测试；不修改 F3 的 VM/automation 文件。

- [x] 用真实 upload 入口与 counting stream 建立失败回归，区别本地读取量和大文件上传次数。
- [x] 每书/账号独立 AtomicFile 快照；canonical source ID 和完整强 token 定位资源，不沿用旧 asset name。
- [x] 首版仅复用 app files/cache 私有范围且具有 dev/inode/size/mtime(ns)/ctime(ns) 的可靠文件；API 26、stat 不可得、外部路径及无可信版本 content URI 完整读取。
- [x] 资源读取前后身份一致才缓存；可信源中途改变则拒绝本次上传，metadata-only 提交前再次检查所用 token。
- [x] 漫画 identity 复用当次 inspect 的资源 SHA；小说完整 text-v1 按有序可信输入缓存，保持跨章去空白算法，不拼接分章 SHA 冒充原算法。
- [x] 缓存 schema、长度/数量、字段和校验失败均按 miss 处理；缓存写失败不阻止正确备份。
- [x] 每次读取远端 manifest 并保留 assets/contentBook 比较；新 ZIP 实际读资源并保留 `items == inspected`，断点和账号隔离不变。
- [x] 验证暖记录同步可信资源读取为 0，重启 service 仍复用；所有资源类别、同大小同mtime修改、外部来源、损坏缓存、取消、远端变化和 ZIP 前修改安全回退或拒绝。

## 3. 集成与收尾

- [x] 专属红绿回归完成，独立复核需求与代码质量，修复重要发现。
- [x] 执行云备份契约及现有关键回归，再跑全量单元测试和 APK 打包。
- [x] 更新台账与第二批记录，注明保守复用边界、已有算法限制与设备测量状态。
- [x] 提交、推送并核对远端 SHA；保持用户界面提交可独立追溯，不自动合并 main。
