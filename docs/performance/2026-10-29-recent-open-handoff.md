# 最近阅读无加载动画交接

用户实测最近阅读书打开仍露出约200–300ms翻书动画，希望最近本完全没有动画。develop；只修首开可见交接，不放宽位置/READY或复用校验，不用截图假页、不加最低展示时长，不扩缓存。

## 根因与方案

EReadApp仅将TXT的nativePageReady初始化为false，真实书库保留至正文就绪。ReaderScreen的EPUB/MOBI/PDF early route未把onContentReady/preparingBehindLibrary传给EngineReaderScreen，后者又在ReaderSessionHost.placeholder及firstPainted前分别绘制骨架。即使Foliate复用最近会话，resume仍需重新挂载恢复CFI，这段短等待也必然露动画。

在首页/书架统一openFromLibrary入口，必须在vm.open更新lastReadAt之前判断该模式最近阅读书。仅最近本EPUB/MOBI和既有TXT使用书库覆盖，首开真实页面位置+READY+帧就绪后交接；普通新书/PDF入口不改。源链接检查仍由VM的openJob拥有，重复点击正在准备的同一本书不重启会话。

Engine两处骨架在书库真实覆盖期间都不创建，firstPainted的既有位置/READY/帧条件保留；首次错误/密码/FAILED同样释放书库以显示错误控件。回调校验当前书ID与contentVersion，book.id内的后续字体/版本编辑重排不重新启用书库门控。

## 计划与修改路径

- [x] EReadApp.kt：最近书点击前快照、同书防重复、书库交接与ID/版本回调校验。
- [x] ReaderScreen.kt：向engine路由透传ready与真实书库覆盖状态。
- [x] EngineReaderScreen.kt：首次paint/error通知父层，两处开书骨架受覆盖状态约束。
- [x] 仅增量对抗审查与有意义的临时状态探针，规定构建与APK核验。
- [x] 完成后按用户新授权提交推送发布。未启动设备，不声称每次进程冷启动零IO或已测手机时延。

增量审查确认A准备期间点链接书B、B来源检查尚未激活时，A旧ready仅按ID校验会提前交接，已补libraryOpenGeneration与每个书籍展示实例readinessGeneration。父回调稳定remember绑定版本/展示generation，旧完成不能解除新意图；B源检查失败后留在可操作书库及VM错误提示，用户重选仍活着的A仅重新取得展示权，不再调用vm.open/重建会话。Engine已就绪时会在稳定回调owner变化后重投ready，防止firstPainted事件仅一次导致A永远盖住；普通重组不重复通知。cloudOnly提示不占用展示generation，同书准备中的重复点击不重启。保留已有native就绪语义，不对contentVersion编辑重新启用书库覆盖。

用户追加授权：完成修复和验证后直接推送发布，不持续监听Actions。

## 最终审查与构建

独立luna/high增量审查未发现当前范围阻断。临时状态模型验证模式内最近/普通/TXT/PDF普通路径、cloudOnly、同owner重复点击、A→B链接校验期间拒绝旧ready、B失败后重选A只重放ready不重新open、B成功接管及失败/密码出口通过。它是状态模型，不是Compose运行时或手机测量。Engine/native通知均以稳定回调owner为effect key，避免已就绪实例丢失新的展示授权。

最后native通知重放改动合入后，串行规定compileDebugKotlin/lintVitalRelease/assembleRelease通过（1m16s，160任务/21执行），git diff --check通过。最终APK31,661,581bytes，SHA256 `8f9e0871aa83f084181941359faef1450705aff61e7ff2221aa86d03035320ad`；aapt核验com.luoshu.reader、3.0.0/code46、label洛书。apksigner验证通过，本地Android Debug证书SHA256 `0f154b53a60a4c09c16bdf67b7c47344feac50d146bc6dd6aaf27fe1a8dd1038`；远端发布继续由CI正式证书门禁签名，不上传此调试签名产物冒充正式包。

边界：仅对有现成可靠ready合同的最近EPUB/MOBI和既有TXT交接生效。PDF已有初始anchor不等首图解码，图片书也需额外bitmap首帧合同，本轮不扩，避免去动画却露白。不宣称进程冷启动零读取或手机实测已无单帧闪烁；需用户新版验证。用户授权推送正式包，不持续监听Actions。
