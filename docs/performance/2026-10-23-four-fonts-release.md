# 四款字体、两套默认排版与 1.9.10 正式包

本轮承接 `4c5ee73` 的正式签名及 `274bf06` 的界面裁剪/主题交互修复。用户要求只做与字体相关的增量验证，不跑完整测试。本轮没有合并其他任务 `fix/reader-speech-incremental` 的未完成修改，也未改动 `design/`。

默认字体改为霞鹜臻楷；另外内置霞鹜文楷屏幕版、小赖和悠哉。四套均使用作者官方发布的原始 TrueType 文件，完整 OFL 与版权声明随 APK 保留。移除宋体、黑体、Droid 的内置选择及旧资源。用户最后取消方正楷体，因此最终代码和 APK 均不包含方正字库、导入快捷项或相关构建要求。官方来源、固定版本、字节指纹和 GitHub 关注度的适用边界见[字体说明](../../app/app/src/main/assets/fonts/README.md)。四套字体的 GB2312 常用 6763 字覆盖均完整；未声称涵盖所有生僻字，缺字仍由 Android 回退。

用户确认保留自然与稍宽两种阅读节奏：配置1作为新安装/恢复默认的自然排版，21sp、字距0sp、行距2.0倍、段距.85倍、左右30dp；配置2只把字距改为2.2sp。行距和段距由原对照的2.05/.9略微收拢。两套沿用真实外观配置功能，可编辑与删除；不会删除或覆盖已有自定义配置、导入字体或有效 active ID。初始化标记随本地/云端偏好 JSON 保存，防止删除的预设在自动保存、重启或重置时复活；漫画预设保留零边距。

只迁移精确匹配1.9.9生成的22/3/2.15/.9/30预设；独立修改过的字号、间距和导入文件保留。旧已选文楷映射为屏幕版，已移除的内置字名映射为默认臻楷。字体实际版本继续进入分页缓存键。字体选择沿用共享actor、取消、generation及profile identity检查，不引入主线程同步读字体。

独立对抗性复审发现：恢复默认保留active ID，尚未完成的字体任务可能随后覆盖默认字体。已在ReaderScreen的reset action先invalidate共享选择，再重置；同ID且NonCancellable延迟加载回归覆盖该路径。复审后没有新增确认问题。配置初始化、持久化、删除不复活和旧配置保留亦经只读复审。

最终相关验证共17个增量用例通过，0失败/错误/跳过：默认配置4、字体刷新5、内置字体/缓存3、异步字体选择4、共享面板1。移除方正之后只重跑受影响的目录/内置资源8例，另9例对应源码未变。没有执行完整测试套件或全量lint。见[增量结果](artifacts/font-refresh/font-tests.json)。官方四字体的全表读取、字节校验与常用字覆盖见[字体校验](artifacts/font-refresh/font-validation.json)。

最终Release安装到本任务独立的API36 AVD，确认配置1默认选中、四字体真实可选；配置2切换字距为2.2，关闭进程再打开仍保留配置2，随后可切回自然字距0。只清理了本任务新建AVD内的示例数据，没有清理用户原有应用/模拟器。见[默认正文](artifacts/font-refresh/default-natural-reader.png)、[配置面板](artifacts/font-refresh/four-font-panel.png)、[稍宽正文](artifacts/font-refresh/wide-profile-reader.png)及[设备预览记录](artifacts/font-refresh/device-font-preview.json)。这些是功能/视觉预览，未进行真机帧时间或堆峰值验收，也未据此关闭U1/U2。

产物：`release/android/ERead-1.9.10-release.apk`，包名`com.eyue.reader`，versionCode39，73,188,316 bytes。SHA256：`c0f88f049c70e199ddc7386e47e7f6f39980731346c1eb168d48a356b4de9823`。正式证书沿用1.9.9，SHA256 `d725d104abff746179b854f5c4ab44427d141771e89f5eac799cf1b8f8aedee2`；v2签名、非debuggable、16KiB zip alignment验证通过。APK资源表与四字体实际字节一一匹配，构建前后165个输入文件指纹一致。见[最终产物核对](artifacts/font-refresh/release-verification.json)、[签名](artifacts/font-refresh/apk-signature.txt)、[构建](artifacts/font-refresh/release-build.txt)。沿用正式版可覆盖升级；早期调试签名不相同。没有上传APK或修改公开下载清单。
