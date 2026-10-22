# 内置字体、默认排版与正式安装包

本次以界面修复 `274bf06` 为基础加入字体和正式打包；另一任务的 `fix/reader-speech-incremental` 工作区尚未合入，不混入其未完成改动。最终 APK 的应用源文件、资源与构建配置在打包前后按 SHA256 核对一致。

内置三套实际字体：霞鹜文楷 Lite Medium v1.530、朱雀仿宋 v0.212、AOSP Droid Sans Fallback v2.55b，二进制共 25.33MiB。官方来源、固定提交、完整许可、覆盖取舍和校验信息见 [字体说明](../../app/app/src/main/assets/fonts/README.md)。字体资源不作为用户导入字体路径持久化，不会被云端备份当作本地附件上传。缺字保留 Android 回退。

默认排版按用户截图比例估算为文楷 22sp、字距 3sp、行高 2.15 倍、段距 .9 倍、左右边距 30dp。新安装和恢复默认使用同一套值。旧已保存字段及旧缺字段的隐含默认值分别保留，包含本地设置、外观配置及云端还原；不会把旧 19/0/1.85/.8/24 的阅读偏好静默替换。实际 Release 阅读截图见 [默认文楷](artifacts/reading-release/default-wenkai-reading.png)。

布局与分页共用资源 FontFamily，字体字节版本进入分页缓存标识。选择前在 IO 线程预载，取消与 generation 拒绝迟到请求，并合并最新间距设置。阅读器拥有唯一字体选择任务，紧凑面板与字体弹窗共享，关闭弹窗不丢选择；离开书籍或切换外观配置立即作废旧请求，含 P→Q→P 往返。

独立对抗性审查确认并发现上述“多面板独立任务覆盖”和“配置往返放行旧请求”两个 P2；已修复，新增延迟/取消、共享面板及往返回归通过。审查者后续复审因额度不可用中止，最终修订由主 Agent 复核源码及回归，不声称完成了最终独立复审。

已启动的最终验证在用户要求停止增加完整测试前后完成，结果为 **138 套件、1011 用例，1008 通过、3 个可选 MOBI 语料测试跳过、0 失败、0 错误**；Release lint 与签名构建成功。旧测试中硬编码 19sp/24dp 的操作及缓存样例改为显式旧偏好，保留原断言；恢复默认断言按新值更新。见 [测试摘要](artifacts/reading-release/unit-summary.json)。用户随后明确要求不要随便运行完整测试，因此不再重跑，打包脚本默认也改为仅 assembleRelease，验证需显式启用。

Release 安装在独立新建的 API 36 AVD，未卸载或清除原调试版数据；首次授权、示例开书及默认字体显示正常。`run-as` 确认应用不可调试，签名与 16KiB zip alignment 校验通过。没有进行真机帧率或堆峰值测量，也不把字体大小或模拟器可用性当作性能承诺。

产物：`release/android/ERead-1.9.9-release.apk`，包名 `com.eyue.reader`，versionCode 38，38,534,025 bytes。APK SHA256：`d5d013faa0fa7d7139c5f7a46c518d06db0eba4c013bdb2552b5fc9b363a7e2a`。正式证书 SHA256：`d725d104abff746179b854f5c4ab44427d141771e89f5eac799cf1b8f8aedee2`，RSA 3072，APK v2 签名验证成功。证据见 [签名](artifacts/reading-release/apk-signature.txt) 和 [产物信息](artifacts/reading-release/release-verification.json)。

私有签名身份保存在 `~/.config/eread/signing/eread-production.p12`，配置为同目录 `release.properties`；目录 0700、文件 0600，密码不写入代码、日志或 Git。需要备份整个私有目录以便未来升级仍使用相同证书。独立签名无法覆盖此前调试版，需先备份再迁移。未上传安装包或更新公开下载清单。
