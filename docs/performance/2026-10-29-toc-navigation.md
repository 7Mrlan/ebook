# 平级目录滚动与TXT目录交接

用户反馈：无父子结构的EPUB目录滑动吃力；TXT点击目录跳章出现加载和闪屏，目标为保留进度条现有快速定位体验。分支develop，未动未跟踪的用户附件。

## 根因与计划

- [x] EPUB每个depth0节点都生成stickyHeader，并复用TocPartRow。该行detectVerticalDragGestures无条件consume，滑动被截为逐根项切换；平级目录每章都是root，几乎每一行都拦截。改为仅hasChildren真父节点使用分部吸顶/手势，普通root用TocChapterRow，让LazyColumn接收完整拖动与fling，不删除父子折叠功能。
- [x] TXT目录jumpPage和进度条最终同走jump。jump立刻改变chapterIndex/restoreRequest，未驻留章令reflowing=true，渲染分支出现骨架；目录同一回调关闭，暴露该中间态。不能据“进度条快”就假设它永远不加载，也不能仅删loading判断而让旧文本冒充新章。
- [x] 新jumpFromContents由目录持有准备任务：复用chapterStore.load和readerCachedChapterPages/blocks，完成后同步发布目标文本与分页，再用原jumpPage与精确restore；真实目录保持到定位完成，期间不展示加载动画。连续点击取消旧任务，关闭目录、布局/字体变更、来源/会话变更、其他导航或退后台均有失效守卫，不提前提交目标位置。
- [x] 增量对抗审查与规定compileDebugKotlin/lintVitalRelease/assembleRelease；补验证证据与局限。
- [x] 本地提交。未主动启动设备，不以源码/构建推断手机帧率或每次TXT跳转零磁盘耗时。

## 修改路径

`EngineReaderContents.kt`仅改变root item分类，原目录索引、展开集合、当前章定位与缓存选择保留。`ReaderScreen.kt`目录点击使用准备后交接，不改进度条、全局jump、恢复所有权、缓存大小或持久化协议。

## 构建与边界

最后requested-layout与generation守卫合入后，规定compileDebugKotlin/lintVitalRelease/assembleRelease全部成功（1m6s，160任务/21执行），git diff --check通过。实物APK31,659,436bytes，SHA256 `57eb8f4df71134de81d91cffdbed381b94c4c0f0347d1d95a62194aa04ed7e51`；label洛书、2.0.6/code46、包名com.eyue.reader。apksigner验证通过，本地证书为Android Debug（SHA256 `0f154b53a60a4c09c16bdf67b7c47344feac50d146bc6dd6aaf27fe1a8dd1038`），不冒称正式签名发布包。

空章检查：readerScrollBlocks与readerPaginate都保证返回最少一页(0,0)，不因合法空文本在等待pageCount时卡住。真实父节点的既有分部切换手势按兼容要求保留，本轮只修没有子节点的root回归。目标章不驻留时仍需磁盘读取/必要分页；“不露加载层”由真实目录持有交接实现，不宣称消除了IO或所有手机上零耗时。手机视觉、手势与延迟验收待用户进行。

## 最终增量审查与临时验证

gpt-6-luna/high复审未发现阻断。按用户原句，本轮修复无父子结构的平级目录；保留真实分部的既有手势并非遗漏。临时Kotlin harness自动提取冻结ReaderScreen.kt实际jumpFromContents函数体，使用真实coroutines Job/launch、可延迟取消的Store、简单状态变量、stub分页与轮询snapshotFlow，结果HARNESS_OK：A/B快速点击只B提交；关闭重开取消旧job；owner/current/requested layout/generation/foreground失效不导航/误关；restore等待时generation失效不关；滚动和分页均先publish再jump；restoring=false后才关目录。它验证函数逻辑，不替代Compose snapshot与设备交互。临时源文件/类目录已清理。

本轮在develop仅提交修复及记录，不推送、不发布；用户附件保留。设备滑动/视觉与真实跳转时延等待用户验收，不声称TXT目标准备不需IO。
