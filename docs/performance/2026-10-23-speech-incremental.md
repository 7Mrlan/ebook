# 第三批：按章朗读与 AI 完成状态

日期：2026-10-23。基线 `274bf06`；实施分支 `fix/reader-speech-incremental`。本批代码及定向回归完成，最终全量和用户实机验收待执行。

业务代码提交：`acd5855`。本分支独立于另一任务后续的字体提交 `4c5ee73`，没有改动字体工作区，也没有自动合并 main；后续整合时保留两边提交。

## 修改前重新评审

用户要求每次动手前判断问题是否仍然存在、文档中的手段是否还适用、有无更好方案。该要求已加入项目 AGENTS.md。

F4 当前仍由 ReaderScreen 在启动时读取全部小说章节，并由 `speechTexts` 与引擎 List 持有正文；读取失败还可能变为空串，与已存在的分页范围一起触发越界。旧方案“当前章先播放、有界预取”仍适用。进一步把完整章与起读 anchor 分开，系统朗读也按完整章和绝对字符位置工作，避免依赖旧页面切片；读取错误保留为错误。

F6 当前徽标查询会对全书规划并写入完成 manifest，UI 还为全书完成判断再读一遍。选择复用已有 manifest 作为唯一持久完成事实，以有界内存索引复用源摘要、可读性和角色 seed 计算；不引入重复持久完成数据库。查询只校验记录和真实音频，不顺带生成完成记录。缓存音频存在但完成 manifest 未写成功的中断窗口，保守显示未完成，下一次正常生成或完整播放可建立记录。

F7 当前每章播完会重新求取书首到本章的 seed，再规划当前章与计算摘要。选择传递本次规划已经得到的全章 keys、起始角色 seed 和读取时内容证据，消除结束时重扫。此批无需额外的跨会话前缀数据库；角色朗读从第 K 章启动仍可能需要一次前 K 章扫描来保持角色正确。planner 应报告真实对话终态，不能根据音频切块有没有引号推测。

三项共同使用读取时快照：校验信息必须绑定生成音频所用的旧正文，不能读到新正文后把旧 keys 标为新内容已完成。清理缓存的 generation 从规划前传到最终发布。中途起读只在全章所需音频均存在且全章内容证据有效时才允许建立完成记录。

## 验证记录

第一轮新增回归使用可编译兼容接口保留原生产路径。最初编译发现测试中 `String.length()` 误写，修正为属性后运行成功进入行为断言：5 个套件 44 个用例，16 个目标断言失败，28 个已有断言通过。失败包括完整按章读取契约、旧内容写入新完成记录、partial 完成拒绝、徽标查询改写 manifest、按需跨章、加载暂停/停止与 UI 不传整书正文。snapshot loader 在此阶段为明确未实现接口，其 5 项失败只证明新增契约缺失，不单独作为旧实现缺陷的证据。原路径缺陷由其余行为回归与修改前源码复核共同确认。

红阶段摘要见 [red-summary.json](artifacts/speech-incremental/red-summary.json)。

## 实现与对抗性收尾

- ReaderScreen 使用 `ReaderSpeechSource`，只预备当前章，不再持有 `speechTexts` 全书列表，也不按旧分页范围 substring。初始与后续加载统一经过完整章 snapshot；段落前后跳转按需读目标章。系统引擎释放消费完的章，加载 epoch 与 utterance generation 分开，暂停不丢失未完成加载，停止/重启拒绝旧结果。
- AiReaderSpeech 通过容量 2 的 channel 供给音频，首个音频不等待下一章读取；完整当前章规划携带完成证据，消费后推进到下一章。首章中途起读保留完整上下文与全章所需 keys，只有所有音频实际存在才记完成。批量生成也传递读取时证据，保留既有 3 路并发和原子缓存保护。
- 完成状态只校验已有 manifest，轻量索引最多缓存 8 本书的 digest/readable/seed，单次查询最多留 2 章临时正文。seed 同时依赖源证据、角色与 incoming seed；前章变化沿后继重算，不能把 `seedRoleId(source, null)` 当作通用转移。查询发布检查取消、来源 token 与索引 revision，旧查询不覆盖新索引。
- 暖状态仍检查真实音频文件；删掉任一片段会撤销徽标。正文相同版本内改动、角色变化、前文 seed 变化及清理均有定向覆盖。未知来源每次按章重读，强身份私有文件复用读取时证据；不会把大小与 mtime 当可靠内容版本。

中断前 3 个子 Agent 已保存首轮实现，但最后构建停在索引 Query 私有构造器错误。恢复后修正构造器边界与新增测试的集合调用。主 Agent 对抗性审查又发现：每章重新获取 cache generation 会让清理前的旧会话在下一章恢复写完成记录。新增跨章清理测试先观察到 `expected 0, actual 1`，随后把 generation 固定到显式启动会话时，修复后通过。另将旧 List 兼容入口保持为已裁剪段，不重复套用 full-chapter anchor。

按章规划现在异步运行，4 个旧测试中的“主线程 idle 一次就已创建播放器/开始重试”不再成立。改为等待对应事件再断言，保留原来的暂停、位置和旧回调拒绝断言，没有把异步等待时间当性能指标。

最终执行 9 个朗读/缓存/批量相关套件 88 项，以及 4 个书架/目录/阅读启动相关套件 28 项，共 **116 项全部通过，0 失败、0 错误、0 跳过**。`git diff --check` 通过。详见 [定向验证摘要](artifacts/speech-incremental/targeted-summary.json)。

用户在恢复时明确要求节省用量：各批次只做代码对抗性审查及必要定向回归，实机交用户；全部 MD 修改完成后再明确安排全量。因此本次未执行全量、APK 打包或设备测试，没有使用历史 1004 用例结果替代本次验证。

从 `app/` 执行，使用 JBR 21 与本地 Android SDK：

```sh
./gradlew :app:testDebugUnitTest --tests '*AiSpeechChapterSnapshotRobolectricTest' --tests '*AiSpeechIncrementalStatusRobolectricTest' --tests '*AiReaderSpeechRobolectricTest' --tests '*ReaderSpeechRobolectricTest' --tests '*ReaderSpeechRoleContextRobolectricTest' --tests '*AiSpeechRolePlannerRobolectricTest' --tests '*AiSpeechBatchRobolectricTest' --tests '*AiSpeechParallelRobolectricTest' --tests '*AiSpeechCacheRobolectricTest' --offline --console=plain
./gradlew :app:testDebugUnitTest --tests '*BookshelfSpeechCacheRobolectricTest' --tests '*BookshelfSpeechInfoRobolectricTest' --tests '*ReaderContentsSpeechRobolectricTest' --tests '*ReaderScreenStartupRobolectricTest' --offline --console=plain
```

## 用户实机验收清单

1. 大书从靠后章节启动系统朗读，确认当前句起读、不会先等待整书；连续跨章正常。
2. 分页与连续滚动各从段中启动，检查高亮位置、回退/快进一段、跨章后返回和暂停恢复。
3. AI 角色音色从靠后章节启动，检查前文角色继承及后续跨章；首次为角色读取前文属于保留行为。
4. 加载或合成途中暂停、停止、换引擎/书籍，确认没有自动恢复、串音或旧位置回跳。
5. 生成整章后检查目录和书架徽标，删除/清理音频后徽标消失，旧会话跨章不会恢复完成记录。
6. 编辑正文或角色后检查旧徽标失效；缺失正文应显示错误，不能当作空章直接跳过。真实手机的启动耗时、内存与帧时间另行记录。

## 验收边界

本批不修改字体、主题资源或其他任务未提交的设计文件。它不关闭 F8 云端请求放大、Q3 布局状态整理、C1 非 seekable PDF 量化，也不代替 U1/U2 的真实手机帧时间与 F1 的驻留堆测量。正文读取错误的修复范围限本批触达的朗读链路；其他阅读入口的 Q2 需要单独检查。
