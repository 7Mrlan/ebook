# E阅 2.0.0-rc.1 阅读引擎与设计验收

日期：2026-10-23。基于 `15fcae5`。此版本是设计验收 Pre-release，不是完整验收后的稳定版。用户已明确由设计者进行视觉、实机交互与性能验收；Agent 不再默认启动模拟器或真机，后续仅在用户主动要求时执行。

## 实际接入

- 构建固定为 AGP 9.4.0 / Gradle 9.6.0 / Kotlin 2.4.21 / Compose BOM 2026.09.00 / compileSdk、targetSdk 37 / minSdk 28 / Java 17。依赖统一放在版本目录；使用 AGP 内置 Kotlin、compilerOptions 与 desugaring。应用 ID 和正式签名身份不变。
- EPUB 主阅读链路改为 Readium 3.4.0 的 AssetRetriever、DefaultPublicationParser、PublicationOpener 和实验性 Reflowable/Fixed Compose Rendition，保留原 XHTML/CSS/字体/图片。Toolkit 类型限制在 reader-engine Adapter，界面和设置更新同一会话 Controller。
- TXT 保留原生 Compose；新增严格流式解码、临时磁盘索引和最大 256 Ki UTF-16 字符物理章节片段。支持 UTF-8、GB18030、UTF-16，保留中文段内空白及代理对边界，不再在主导入链路 readBytes 全文。
- MOBI 主导入通过独立 reader-mobi NDK/JNI 模块使用 libmobi 0.12，重建内部 EPUB 后交给 Readium。原文件独立保留；加密、缺失资源、无法完整重建的内容明确拒绝。4 ABI 已构建，未在设备执行 JNI。
- PDF 主阅读器使用 AndroidX PDF 1.0.0-beta01 PdfViewer/PdfViewerState、SandboxedPdfLoader 和官方 PdfDocument。导入只读取元数据，密码在阅读时输入；连续滚动、搜索、选区、页面与缩放定位走官方组件。OCR 默认关闭。
- SAF 入口保留。原文件与解析缓存分离，复制时 SHA-256、类型检测、事务标记、取消/失败清理、启动恢复和去重；ReaderAnchor 保留各格式定位，未知版本原文保留。云备份带上原文件、内部 EPUB 和定位，避免为备份强制整书朗读提取。
- 图标使用用户提供 XingYue-HiRes-v1.1 的 Android 19 份资源原样替换，旧绿色 launcher 已删除；通知单色图标、圆形、自适应图标和仓库展示图同步替换，当前矢量源见 app/branding/。

## 对抗性审查

独立基础审查发现并修复：回调已提交后归属读取失败误删资源、ViewModel 在持久提交前发布候选书架、跨 dispatcher 取消丢失已打开 Publication。提交失败采用候选先持久化、成功再发布；归属不明保留 marker 等待恢复。恢复旧发布顺序的负对照会让故障注入回归失败。

主 Agent 后续复核修复：内部 EPUB 更换后的旧会话失效、1.9.11 旧位置 owner 校验键兼容（固定旧数据先红后绿）、未知定位不能被开书覆盖、PDF 按实际页朗读、新导入 MOBI 原文件禁止覆盖写回。没有将局部审查描述为整套需求已经验收。

## 自动化证据与边界

核心选定回归共 150 例，149 通过、1 个可选真实语料用例跳过，0 失败；结果见 artifacts/modern-engines/focused-regressions.json，包含实际套件、时间与计数，不代表全量测试通过。覆盖事务提交失败/不明归属、重复导入、旧位置/新定位、云备份往返、取消与会话释放、编码/大行/空白/代理对、LAN 权限和 AI 拒绝/取消。发布前追加旧 owner 兼容回归。

libmobi 主机实际验证见 app/reader-mobi/HOST_TEST_RESULTS.md：6 个上游样本与 1 个生成的 CC0 PalmDOC，共 7 个 EPUB 通过 EPUBCheck 5.3.0，每个 0 error / 0 warning。主机验证不能代替 Android JNI 设备验收。

完整历史验证曾执行，设备测试 Provider 遇到 Kotlin 2.4 混合数组类型错误（已作显式 Any? 修复）。全量单测还出现低于 minSdk 的 API 26 用例、历史字体/主题断言、原生分页/朗读 Compose 交互失败；运行在发现问题后停止，没有最终全量通过结论。失败清单保存在 artifacts/modern-engines/historical-suite-observations.txt。不能把这些未收敛问题列为已解决或仅凭 RC 包构建成功宣称稳定。

## 性能记录

只有 TXT 做了真实主机导入对比：Corretto 17、30,000,000 字节 UTF-8 巨型单行，归一化后 11,999,999 UTF-16 字符，流式输出 46 片。预热后 3 轮：新路径含写缓存 571.824 / 407.372 / 451.548 ms；旧 decode+split 加同类 UTF-8 缓存写出 242.303 / 205.095 / 295.351 ms。该负载新路径更慢；收益是固定缓冲和章节上限，不承诺吞吐提速。

EPUB/MOBI/PDF 的导入时间、各格式首次打开/翻页响应、峰值内存、文件缓存大小与旧引擎同条件对比均未测量。没有真机 FPS、帧时间或内存峰值结论。

## 仍未完成的迁移与限制

- TXT 继续现有 Compose UI/位置链路；四格式尚未完全收敛为同一个 ReaderSession 实现。旧缓存、旧编辑与新引擎的兼容代码仍保留，不能称为正式迁移清理完成。
- 新出版物当前提供当前章节/页的系统或 AI 朗读。跨章连续队列、精确句子跟随、整书 AI 缓存生成与原有角色上下文还需迁移；旧链路的 F4/F6/F7/F8 不据此关闭。
- 原书图片保留并交由引擎布局；图片点击预览、非线性脚注等内容级交互尚未完整接入。上下翻页、原生仿真动画、背景图片和简繁转换没有完全迁移至新出版物界面。
- 旧 EPUB/MOBI 字符偏移保留，首次按章节近似打开并提示；无法精确投射的旧批注保留在列表。PDF 原有批注保留，但没有矩形坐标的旧记录不能伪造图形覆盖；PDF 划线暂不绘制。
- Readium #745/#746/#761 的触摸、横向选区、样式修改后位置恢复尚待设计者验证；普通样式变化不重建会话的宿主回归已验证。
- libmobi 复杂 PalmDOC 上游样本有资源索引不一致，明确 RESOURCE_MISSING；Print Replica、加密内容拒绝。单次原生解析无中途取消 API，阶段之间与资源块可以取消。原文件/文本/资源预算分别 512 MiB / 256 MiB / 1 GiB，不等于实际峰值内存。
- 无 BOM 的任意中文 UTF-16 无法与旧编码可靠消歧；只在明确字节分布证据下识别。TXT 目录正则按逻辑行处理，显式跨行表达式拒绝，临时 UTF-16 索引增加磁盘 I/O。

## 设计者验收（负责人：设计者／用户，当前全部待验收）

1. 覆盖升级 1.9.11：桌面/圆形/自适应/单色/通知的新图标，应用名称与数据保留；三种皮肤、字体、深浅色和系统返回。
2. EPUB：合法 EPUB2/3 与中文图文、标题、图片比例、嵌入字体、复杂 CSS、目录、内部链接，重排与固定布局，滚动/横向分页。
3. Readium 触摸：快速翻页与系统返回、长按及横向拖动选区、复制/高亮/笔记；连续改字号/行距/方向/窗口后核对原句位置；普通 UI 设置不闪回书首。
4. TXT：UTF-8/GB18030/UTF-16、无标题超大单行、章节目录、中文空白、搜索、字号与窗口变化、书签与批注恢复；取消后重试不留坏记录。
5. MOBI/KF8/AZW3：图片、字体、NCX/nav、正文完整；异常、加密与资源缺失明确失败，原文件保留；跨 ABI 设备实际 JNI 打开。
6. PDF：普通/密码/扫描文档；连续滚动、快速定位、缩放、选区复制、搜索、杀进程后位置与缩放恢复；旧笔记可见，默认不触发网络 OCR。
7. 迁移与恢复：旧书签/高亮/批注/最新阅读位置，云端上传→删除本地→下载恢复；失败和取消不得损坏书架；离线打开完整原文件。
8. Android 17：LAN WebDAV/自定义 AI 首次请求、拒绝、系统撤权、后台失败、离页取消；默认离线不弹权限，通知/后台音频/SAF 行为。
9. 同一设备、资源、设置、冷热缓存条件比较旧版与本版，逐格式记录导入/首开/翻页响应、峰值内存和缓存体积；通过之前不填写“已通过”。

用户主动要求之前，Agent 不执行以上设备验收。

本次仅发布引擎与图标的隔离快照。软件内更新、自动发布工作流与设置页由并行任务维护，本快照保留其原有实现；请从本次 Release 手动下载。未夹带 .github/、根 scripts/、调色研究或 design/。

## 最终发布核对

隔离分支 `codex/modern-reader-engines-rc1` 的正式签名 Release 构建与 vital lint 通过，实际 Kotlin 编译器解析为 2.4.21。最终核心回归 150 例：149 通过，1 个可选真实语料用例跳过，0 失败。

APK 为 `ERead-2.0.0-rc.1-release.apk`，versionCode 41，147732945 bytes（约 140.9 MiB）。SHA256：`8168ac69c8b834004bbf0f162a38289c7c81e2677d67a284648ef49906edf627`。正式证书 SHA256：`d725d104abff746179b854f5c4ab44427d141771e89f5eac799cf1b8f8aedee2`，与 1.9.11 相同。

核对了包名、最低/目标 SDK、非 debuggable、16 KiB ZIP 对齐、4 ABI 的双 native 库、19 份原始图标及包内 19 个 launcher 配置；旧 drawable/ic_launcher 资源已不存在。AAPT 重命名资源文件，因此以编译资源表核对。证据见 artifacts/modern-engines/release-verification.json 与 compiler-version.txt。普通字体切换不改变会话身份的两个回归先红后绿。设备、视觉和性能仍由设计者验收。

## RC2 后续

上述未完成迁移项在 RC2 继续实施，当前状态以[RC2 阅读流程记录](2026-10-23-reader-rc2.md)为准。RC1 的测试结果不外推至 RC2；设备与性能仍待验收。
