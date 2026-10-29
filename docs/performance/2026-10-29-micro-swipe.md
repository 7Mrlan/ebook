# 极轻微翻页回摆与边缘触摸

用户报告极轻微左滑有短距离左右回摆，边缘更明显、中央较少。分支develop；不更换引擎、不开新灵敏度配置，不动原生滚动与目录。边缘系统接管尚无设备证据，不臆断是系统返回手势问题。

## 因果与方案

1. controller起滑已有8px门槛，但开始拖动后预览直接按原点位移符号选方向，过0立即销毁/重建反向preview，缺少换向迟滞。新增方向锁：反向越过原点不足8px时投影钳0，保留当前预览；超过反向8px才真正换向。起滑和提交阈值不提高、不加计时等待，不用速度的瞬时符号决定翻哪一页。退回中性区松手仍取消，明显反向仍可用。
2. 冷目标先使当前页少量位移，异步准备完成后PageTransition构造器同步draw(0)，随后render(currentProgress)才排入rAF，产生一帧回原点。构造器改为同步绘制当前有效进度，拖动接入与松手后首次建立动画都传入现有进度；三种效果/两种轴/RTL符号计算保持原样。
3. 零进度不能再次调用forward(0)重选反方向。deck仅把已有动画收回0，不切换预览；补准备结果null保护。既有owner/token/generation、点击抑制、多指/缩放/选区/cancel保护保留。

## 修改路径与验证状态

- [x] paged-touch.js：物理有符号位移做换向迟滞，输出连续投影增量；RTL映射仍由已有mapPageInput负责。
- [x] page-deck.js：零位移保留预览、异步接入同步当前进度、空结果守卫。
- [x] page-transition.js：构造时接受当前进度并同步绘制，不再强制回0。
- [x] 临时实际生产controller与transition构造器负正对照63项断言：边缘/中央起点14/25/250/550、横/纵轴、中性噪声、真实反向、退回取消、点按、busy，以及三种效果/双符号/双轴初始绘制；旧controller确实出现负向投影，旧构造器确实先画0。假DOM仅验证构造器写入值，不冒充WebView/GPU帧采样。
- [x] 最终增量审查、规定构建与实际APK核验。
- [x] 本地提交；本轮未启动设备，极轻边缘手感/系统touchcancel与FPS待用户验收。

## 最终证据与交付边界

独立gpt-6-luna/high增量审查未发现确证阻断，补充临时controller探针通过跨原点/真实反向、touchcancel、多指、缩放、选区、原点release、取消后合成click抑制与键盘detail=0保留。核验迟滞区内保留preview、有效signed distance对齐松手方向、late promise token守卫和null owner释放。临时探针未加入仓库。原生TXT检测器本就每次手势只在首个过slop的drag锁定一次方向，不经过本轮预览换向链路，保持不改。

最终compileDebugKotlin/lintVitalRelease/assembleRelease通过（9s，160任务/19执行），git diff --check通过。实物APK31,661,389bytes，SHA256 `8a83e86fb68f789720ba61fc3e9f49a51482e926b9f9162ca7e26c8c60e54e7a`；三项修改JS与源码逐字节相同；aapt核验com.luoshu.reader、3.0.0/code46、label洛书。apksigner通过，本地Android Debug证书SHA256 `0f154b53a60a4c09c16bdf67b7c47344feac50d146bc6dd6aaf27fe1a8dd1038`，不作为正式签名发布包。

本轮只本地提交、不推送发布。没有启动设备，不声称捕获到用户手机的边缘系统事件或已确认帧级无抖；系统接管导致的touchcancel仍按现有取消协议恢复原页，真实贴边轻滑、三种动画与RTL/上下手感待用户验证。

## 发布授权

用户随后明确要求推送并发布，本轮仅本地提交限制已撤销。源码修复0fb29dd；已核对并合回远端main的build66发布清单，仅update.json与release/update.json。应用/发布源与已验证修复一致，沿用com.luoshu.reader、3.0.0基线、CI自动递增与正式证书门禁。推送main触发Android Release，不重复dispatch、不持续监听Actions，不把触发写成APK已生成。
