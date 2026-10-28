# 出版物整页背景与左右白条

用户截图为《诡秘之主》分部页和制作说明页。按用户要求在develop修复、增量对抗审查，只本地提交、不推送发布。用户附件目录保留，不加入提交。

## 根因与失效补丁

真实样书 `/tmp/guimi.epub`：`OEBPS/Text/Chapter_0001.xhtml` 的body.part带part-back.png、#282523底色、100% 100%背景尺寸；Description.xhtml 的body.description带description-back.png和cover背景尺寸。html/body同时有95%高度与出版内边距。普通正文列宽/边距约束不是完整页面画布，图片却仍画在body正文盒子上；Kotlin再无条件对html/body注入纸色!important，抑制原有背景传播，左右暴露纸色。

进入本轮时未提交的pageBackground补丁先读取被纸色覆盖后的computed颜色，只要非透明便返回纯色，会丢弃整页图片；中心取色还可能把卡片当画布。已按用户明确要求清理这部分surface-utils/paginator修改及对应UPSTREAM说明，没有保留第二套无效推断逻辑。

## Readest对照与选择

已读取Readest默认分支 `.gitmodules`（blob0805739937336ac3c1f6700f6822ddc7cf4f61cf），确认其foliate子仓库为readest/foliate-js。其paginator.js（blob bc9565bcd0062e4eeff4c20f3f833f1d71d37f31）在load中保存docBackground，清body背景，在各view/分页背景分段绘制；style.ts（blob18e4f3dee0589bbfc52ad033f62588cd473490f6）区分theme背景和overrideColor。来源：https://github.com/readest/foliate-js/blob/main/paginator.js 、https://github.com/readest/readest/blob/main/apps/readest-app/src/utils/style.ts 。这是本轮查询的文件版本，不把其其他大型分页/手势算法移植进来。

采用背景/正文分层原则：新publication-background.js在读者CSS注入前捕获真实root/body背景图shorthand（包括绝对资源URL、底色、尺寸、位置与repeat），只对有根背景图的文档标记；以WeakMap归属于文档生命周期，不猜测中心子元素。原root/body背景清除，continuous每章surface和分页既有背景层单独绘制一次，横跨阅读边距；普通无图正文保持五种纸色及夜间文字策略。插图画布保留出版文字配色，局部卡片/标签不改。带背景的滚动章节至少占一视口，避免背景没有DOM高度而短页折叠；普通短章高度算法不变。固定版式不进入此路径。

## 计划与状态

- [x] 样书/CSS/注入/边距因果追踪，Readest实际源码对照。
- [x] 清理采样补丁，统一滚动/分页出版背景所有权，保留普通纸色与局部背景。
- [x] 真实Chrome生产模块负/正对照，普通纸色/卡片与分页验证。
- [x] 增量对抗审查、最终规定构建与APK资源/hash核验。
- [x] 本地提交；不推送、不发布，不声称手机视觉验收已通过。

## 验证

临时隔离Chrome加载生产ScrollFrame、真实样书XHTML/CSS/图片与旧HEAD模块做负正对照，575×1280视口：两页旧版左右x25/30/545/550、y200的8个像素全部为纸色rgb(248,250,255)，新版本均恢复书内暗底/花边（如分部页93,85,72及40,37,35），不再为白条。捕获的图片URL绝对化并可从父surface正确绘制；只保留一份整页背景，body/root为none。分部/说明页原短extent613/472，新为1280，确保画布不被无DOM高度折叠。真实生产Paginator两页加载、同章goto、destroy通过，均为3列（含两侧边界列），body背景none。普通无根图片文档未标记、日间纸色注入有效，局部深色card及其渐变未提升/清除。

此为桌面Chrome真实模块/像素验证，使用当前纸色规则的最小CSS，不冒称Android WebView或用户全部阅读设置的设备验收。未启动模拟器/实机，未测FPS或开书提速。

gpt-6-luna/high增量审查确认捕获先于reader CSS，doc WeakMap不增加强驻留，样式改变不重新采样，固定版式不经过此路径，无阻断。明确边界：纯solid-color页面仍按普通纸色策略处理，本轮只提升具有根背景图的出版画布；不推断中心wrapper背景为整页，也不扩大覆盖本地卡片。

最终规定compileDebugKotlin/lintVitalRelease/assembleRelease通过（16s，160任务/19执行；此前中间包不作最终证据）。实物APK31,642,984bytes，SHA256 `5f7125cd195743ca161794c4fbe231987d243642bd8a5669d75cab10ef7a8c38`，三项JS资产逐字节等于源码，UPSTREAM八项core hash核对一致。apksigner验证通过，当前本地Android Debug证书SHA256 `0f154b53a60a4c09c16bdf67b7c47344feac50d146bc6dd6aaf27fe1a8dd1038`，不作为正式签名发布包。

## 发布授权与交付

用户随后明确要求推送并发布新版本，用于手机验证，撤销本轮仅本地提交限制。发布源码为deff379；已核对远端main仅新增build64的update.json和release/update.json并合回develop，未引入其他源码变动。沿用main的Android Release自动递增版本号、正式证书与包信息门禁；推送后不重复dispatch、不持续监听Actions，不将触发打包声称为APK已产出。
