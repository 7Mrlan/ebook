# APK 体积减半：R8、字体子集与包体裁剪

日期：2026-10-24。分支：`codex/modern-reader-engines-rc1`（2.0.0 出包分支）。前置调研：主工作区的
`docs/performance/2026-10-24-apk-size.md`（含逐字节测量方法与四轮实验构建）。

本轮把调研方案落地：release APK 141.2 MB → **62.7 MB**（−55.6%），安装后首开投影与磁盘占用同步下降。
所有体积数字来自真实构建产物的逐 entry 解包；设备端交互验收仍未做（见文末）。

## 改动清单

### 1. 字体 GBK 子集化（另一会话产出，本轮验收 + 元数据补全）

- 五套字体按 GBK 字表子集化：86.0 → 60.2 MB（原始），APK 内压缩 54.1 → 39.6 MB。
- 本轮用主工作区的原始字体做了零缺失验收：五套对「原始 cmap ∩ GBK 字表」的缺失均为 0；被裁字符全部在 GBK 之外（扩展 A/B、兼容区），继续由系统回退。`ReaderFonts.kt` 五个 revision 与新字节 SHA256 前 16 位逐一核对一致。
- 补全：`assets/fonts/README.md` 更新字节数、双 SHA256（原始/打包）、GBK 子集化说明与合计；hinting 实际已随子集去除，文档如实记录（仅小赖原本带微量 hinting）。`BundledReaderFontsRobolectricTest` 的 revision 断言同步更新。
- 新增 `app/scripts/subset-reader-fonts.py`：确定性 GBK 字表 + fontTools 子集 + 零缺失自检 + JSON 报告，作为后续换字体的唯一口径（本轮打包字体即此口径产出）。
- revision 是分页缓存键：换字后首次开书会重排一次（既有约束，未改变）。

### 2. 打开 R8 + 资源压缩（本轮最大单项）

- `isMinifyEnabled = true` + `isShrinkResources = true` + `proguard-android-optimize.txt`。
- 新增 `app/app/proguard-rules.pro`：整包 keep `org.readium.**`、`androidx.pdf.**`、`org.bouncycastle.**`、`com.tom_roush.**`（八个 Readium AAR 与 androidx.pdf 均无 consumer 规则，已逐个解包确认）；保留 `SourceFile,LineNumberTable` 与注解属性。
- 定向 `-dontwarn com.gemalto.jp2.**`：pdfbox 的 JPEG2000 过滤器引用的 gemalto 可选库本来就不在包内，运行时行为不变。
- JNI/Worker/WebView 桥预检：`reader-mobi` consumer 规则 keep `NativeMobi`；`work-runtime` 自带规则 keep Worker 子类名与构造器；Readium 整包 keep 覆盖其 JS 桥。构建后 dex 抽查：MainActivity、NativeMobi、BouncyCastleProvider、ReaderAudioService、两个 Worker、R2BasicWebView、PdfView、kotlin-reflect 全部在。
- dex：73.7 → 16.26 MB（2 个文件），方法数 307,441 → 约 10 万（R8 mapping 同步产出）。

### 3. 包体裁剪三件套

- `packaging.resources.excludes += "org/bouncycastle/pqc/**"`：bcprov 的后量子密码查表 3.96 MB，PDF 解密只用经典 JCE 算法，pqc 类本身保留。
- `androidResources.localeFilters = ["zh"]`：87 个库级语言翻译裁掉，arsc 2.22 → 0.27 MB（应用自身只有 `values` 目录，不受影响）。
- `ignoreAssetsPattern` 排除 `*.map`：Readium 的 4 个开发用 sourcemap。注意 `packaging.resources.excludes` 对 AAR assets 无效（实测），必须走 aapt 忽略模式。新旧 APK 资产逐项 diff：只少 4 个 .map，无其他变化。

### 4. 缺陷修复

- **`ReaderWebFonts` 旧字体副本永久残留**：字体 revision 更新后，旧 build 投影到 `filesDir/reader-web-fonts/` 的文件（约 86 MB）从不删除。现在投影完成后在互斥锁内清扫不在当前 revision 集内的文件（含 AtomicFile 中断遗留的 `.new` 临时文件）。APK 更新必然重启进程，不存在活动会话仍引用旧文件的情况。新增 `ReaderWebFontsProjectionRobolectricTest` 回归。
- **`ReaderOpenSnapshot.captureAndStore` 早退不回调**：activity/window 为空或翻页层未布局（`bounds` 初始 `Rect.Zero`，开书瞬间退出即可触发）时直接 return，而 `closeReader()` 把关闭动作完全托付给该回调——这些路径下阅读器无法关闭。已改为所有早退路径必回调，并补 `unusableCaptureStillReportsDoneSoClosingNeverStalls` 回归。
- **`build-release.sh` 归档 mapping.txt**：R8 之后崩溃栈需要 mapping 还原；发布脚本现在把 `mapping/release/mapping.txt` 复制为 `release/android/ERead-<version>-release.mapping.txt`，缺失时显式告警。

## 体积核对（真实产物）

| 分组 | 2.0.0 正式版 | 本轮构建 |
| --- | --- | --- |
| APK 总计 | 141.2 MB | **62.7 MB** |
| dex | 73.74 MB | 16.26 MB |
| 字体（压缩后） | 54.05 MB | 39.59 MB |
| resources.arsc | 2.22 MB | 0.27 MB |
| bc 后量子查表 | 4.02 MB | 0 |
| assets | 3.91 MB | 3.62 MB（去 sourcemap） |
| 首开字体投影写入 | 86.0 MB | 60.2 MB |

与调研文档预期一致（实验构建 62.7 MB；本轮 dex 略小是因为符号表在无全集 keep 下更紧）。

## 验证与剩余限制

- 自动化：`./gradlew :app:testDebugUnitTest --console=plain` 全量 150 套件 1067 例，41 失败/3 跳过——失败全部落在台账既有的朗读交互/封面/主题批次（与 rc2 基线同源，无新增）；本轮相关的 BundledReaderFonts（3）、ReaderFontRefresh（6）、ReaderWebFontsProjection（1）、ReaderOpenSnapshot（3，含早退回调回归）共 13 例全部通过。R8 产物经 dex 抽查与资产逐项 diff 核对；APK 内字体与仓库逐字节一致（SHA256 比对）。
- **未做设备验收**（按分工归设计者）：EPUB/MOBI/PDF 打开、五字体切换与字形回退观感（GBK 之外字符混排）、朗读定位、云端同步、Worker 后台任务、R8 混淆后的整体冒烟与 mapping 还原演练。R8 运行时行为只能真机确认。
- 快照与字体的已知交互：升级后首个开书可能显示一帧旧字形渲染的快照（styleKey 按字体名而非字节），下一次离开阅读器即自愈；未改代码。
- 字体子集未跑真实书语缺字统计；GBK 字表覆盖已零缺失验收，风险集中在 GBK 之外的生僻字（设计如此）。
- 并发环境说明：本批与另一会话（快照/翻页批）共写同一 worktree，先后两次测试报告合并因并发构建损坏，最终一次在对方停笔后独立跑完；结果以上述 1067 例为准。

## 追记（2026-10-24）：R8 启动闪退与 2.0.3 热修复

- **真机反馈**：2.0.2 正式包安装后启动即闪退（点图标瞬间弹回桌面）。
- **复现与根因**：模拟器 Medium_Phone_API_36.0（API 36）安装 2.0.2 正式包稳定复现，崩溃日志为 `java.lang.NoSuchMethodException: androidx.work.impl.WorkDatabase_Impl.<init> []`，发生在 `androidx.startup.InitializationProvider` 初始化 WorkManager 时。根因：`proguard-android-optimize.txt` 的优化（水平类合并）移除了 Room 生成实现类的无参构造函数，而 Room 通过反射 `getDeclaredConstructor()` 实例化它；此前排查的 Worker 类名（androidx.work 自带 consumer 规则已 keep）与 MainActivity 均未混淆，非成因。
- **修复**：`proguard-rules.pro` 增加 `-keep class * extends androidx.room.RoomDatabase { <init>(); }`（精确到构造函数，类名与体积优化不受影响）。
- **验证**：2.0.3（versionCode 46）同模拟器全新安装 + 冷启动两次，进程存活、界面正常渲染、crash 缓冲区 0 条 FATAL；瘦身效果保留（APK 仍约 63MB，R8 继续开启）。
- **教训**：Robolectric 全量绿跑在非混淆 debug 构建上，无法覆盖 R8 运行时行为；开启 optimize 后，凡反射实例化（Room/WorkManager/序列化）必须在真机或模拟器做启动冒烟，发布检查单需补此项。
