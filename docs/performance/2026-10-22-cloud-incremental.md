# 第二批：云备份增量计算与资源摘要复用

日期：2026-10-22。开发基线为原生界面提交 `af9048b`，该提交已推送到 `codex/native-themes`；本批位于 `fix/cloud-backup-incremental`，不修改界面设计，不自动合并 main，未跟踪 `design/` 保留原状。

## F3：单书变化只重算相关指纹

新增 `CloudBackupFingerprintIndex`，依赖为规范化 Book、本书按 ID 稳定排序的标注、相应小说/漫画设置，以及 fresh 算法实际命中的第一项分组。标注与分组在输入列表引用变化时统一建索引，避免每本书重复筛选整库。

命中条件包含 30 秒观察有效期；阅读时长、界面皮肤、lastReadAt 和 cloudBackupAt 等不参与原摘要的变化不会在有效期内触发序列化或资源属性检查。书籍进度、内容版本、角色、所属标注、相关模式设置或分组改变时，仅失效受影响项。删除或取消云备份资格后，已提交索引清除对应条目。

扫描在 IO 中构造候选，不直接修改共享缓存。ViewModel 回到主线程后再次检查取消，确认状态对象、账号和 force epoch 仍匹配才提交候选及 badge。索引也拒绝基于旧快照的候选，取消、异常与过期结果不会更新缓存有效期。

前台恢复和账号有效身份改变会强制下一轮重验。30 秒到期在下一次状态或历史观察时生效，**没有后台 ticker，也不承诺空闲页面每 30 秒主动扫描**。上传历史变化仍重新比较各书的 uploadedDigest，不复用旧 dirty 结果。

Worker、明确上传与清理继续调用原始 fresh `records-v2` 算法，没有改变输出字节或历史版本。原算法只检查其既定资源集合的 length/mtime，跳过 content URI，且没有覆盖全部脚注/标注图片等路径；本批不扩大这些语义，不宣称能检测同大小同 mtime 的任意外部替换。

## F5：可信未变资源复用摘要

新增 `CloudResourceAccess` 与每书、每账号独立的 `ResourceDigestCache`。生产默认只信任 canonical 路径位于应用 files/cache 私有范围、API 27+ 且能取得完整 dev/inode/size/mtime(ns)/ctime(ns) 的文件。API 26、外部文件、content URI 或 stat 不可得时，保持实际读取。大小与 mtime 相同本身不授权复用。

缓存以 canonical 来源身份定位，asset name 每次按照现有 remap 顺序生成；同源别名或资源槽位变化不能错误继承旧归档位置。所有现有实际资源均经过同一映射，包括原始文件、封面、正文、漫画/PDF 页、插图、脚注、标注与定位图片、字体、背景和未启用外观 profile 的资源。

读取前后及 manifest 发布前核验已观察的强 token。漫画内容身份复用当次 inspect 的 SHA，冷路径不再为 identity 第三次读取同一源；小说保留原始 whole text-v1 跨章去空白算法，按有序可信输入缓存整个结果，不以分章 SHA 拼接替代。

快照使用 AtomicFile、schema、字段/数量/总长度和 SHA 校验，最大 16 MiB；校验失败按 miss 重新读取。缓存写失败不阻止正确备份。全部来源都不可信且没有可保存 identity 时，不写空检查点。临时读取失败返回的 null identity 不作为成功结果持久缓存，下一次仍能恢复计算。

每次上传仍读取当次远端 manifest，按原 assets/contentBook 条件判断 metadata-only。新 ZIP 仍实际读取资源、计算摘要并检查 `items == inspected`。缓存不授权跳过远端状态、取消、书锁、catalog 锁、断点校验或账号隔离。

## 证据与边界

- 红阶段已用真实 fresh 计算与计数证明单书进度造成无关书重算；用真实 upload 的源流计数证明暖记录同步仍重读资源、漫画 identity 存在额外一遍读取。
- 36 项首轮核心回归通过。新增 ViewModel-only 生命周期测试补齐测试环境的 Snapshot apply 通知后，原 3 项运行时断言通过，未修改生产逻辑或放宽断言。
- 需求复审发现并修复两个边界：临时失败的小说 identity 被永久缓存为 null，以及单行合法但总长度非法的缓存阻止备份；两项新增回归均先复现失败。
- 源流计数覆盖 inspect、identity 与 ZIP。**lazy EPUB 的 materializeCloudBook 和首传封面缩略图仍有独立直接文件读取**，未由本批优化；计数为零不等于整次操作无 I/O，也不适用于上述直接路径。
- 最终全量为 134 个套件、994 个用例：991 通过、3 个可选真实 MOBI 语料测试跳过、0 失败、0 错误；相对界面基线新增 42 个单元用例。应用 APK 和 AndroidTest APK 均构建成功，最后一次完整命令返回 BUILD SUCCESSFUL。
- API 36 / arm64 模拟器 `emulator-5554` 运行 3 项设备测试，全部通过：实际 Os.stat 私有源暖命中、同大小恢复精确 mtime 后 ctime 失效、同 mtime 原子替换后 inode 失效。覆盖安装使用 `adb install -r -t`，没有清空应用数据。
- 模拟器测试使用隔离的私有目录和本地 fake transport，测量实际 Android 文件流与 stat，不访问用户 WebDAV 账户；它不代表真实手机或远端服务耗时。
- 需求复审与独立代码质量复审均完成，重要发现已修正并有回归覆盖；`git diff --check` 通过。

后续仍按[性能台账](README.md)处理 F4/F6/F7 朗读与索引、F8 云端请求放大，以及既有设备性能验收。

## 可复现命令与产物

从 `app/` 使用 Android Studio JBR 21、SDK 35 执行：

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest --console=plain
adb -s emulator-5554 install -r -t app/build/outputs/apk/debug/app-debug.apk
adb -s emulator-5554 install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s emulator-5554 shell am instrument -w -r -e class com.eyue.reader.data.cloud.CloudResourceDigestDeviceTest com.eyue.reader.test/androidx.test.runner.AndroidJUnitRunner
```

首次离线构建设备测试包因尚未缓存 Android Test 依赖失败，联网解析后完整构建通过。生命周期测试首次失败来自无 Composition 的测试环境未发送 Snapshot apply 通知；补齐通知后原断言通过，未扩大等待或放宽断言。

证据：[验证摘要](artifacts/cloud-incremental/verification-summary.json)、[设备原始输出](artifacts/cloud-incremental/device-tests.txt)。测试计划见 [第二批计划](../superpowers/plans/2026-10-21-cloud-incremental.md)。

## 提交边界

- `af9048b`：用户已完成的原生界面，推送到 `codex/native-themes`。
- `652d2cb`：F3 按书指纹复用及生命周期回归。
- `820e73d`：F5 可信私有资源摘要复用、完整性回归及设备用例。

本批优化分支从界面提交派生，原界面与两个优化可独立追溯；未合并 main。
