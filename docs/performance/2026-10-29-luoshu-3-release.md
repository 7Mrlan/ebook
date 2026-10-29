# 洛书3.0.0独立包发布

用户授权合并另一个AI的背景修复与本轮目录修复，发布大版本，并修改包名以便保留旧版同时安装。

已确认本地develop包含0fc4359阅读色对/背景修复、7de0b6b目录修复、deff379出版画布修复；开始时仅用户附件未跟踪，无未提交源码。

选择applicationId `com.luoshu.reader`，显示名洛书，版本基线3.0.0；保留源码namespace `com.eyue.reader`，避免无关全树包重命名。新旧应用身份不同，各自书库/偏好/权限/Worker独立，旧数据不会自动迁移。CI正式和预发布APK包名门禁同步更新，正式证书门禁保留。版本号仍由prepare-release按正式清单/草稿预留递增，不重置为小编号。

计划：核对Manifest最终组件完整类名、provider/权限authority无旧包冲突，规定构建与APK/签名核验，增量复审后提交推送develop/main触发正式包；不监听Actions，不提前声称云端APK已生成。不启动设备，也不在日志读取签名口令。

## 完成验证

主Agent使用Android Studio JBR执行规定compileDebugKotlin/lintVitalRelease/assembleRelease，全部通过（1m29s，160任务/37执行）。最终APK31,661,065bytes，SHA256 `238e4fcb51b3dc59935f8544bc2c00876df1b9523dce4ed9b0c2d03c2ffe74f9`；aapt确认com.luoshu.reader、3.0.0/code46、label洛书，启动类com.eyue.reader.MainActivity正确。合并Manifest应用类正确，androidx-startup provider与DYNAMIC_RECEIVER权限均使用新安装包名，不与旧版冲突。实际包中publication-background.js/reader-colors.js/host.js与源码逐字节相同，包含两方背景修复。

独立luna/high增量审查未发现并存阻断：媒体PendingIntent显式指向自身服务，Receiver不导出，私有存储/WorkManager按applicationId隔离；未发现旧包固定authority或setPackage依赖。审查Agent未成功启动系统默认Java构建，构建结论以上述主Agent明确指定JBR的实际成功输出为准。未做设备安装或交互验收。

本地APK apksigner验证通过但使用Android Debug证书（SHA256 `0f154b53a60a4c09c16bdf67b7c47344feac50d146bc6dd6aaf27fe1a8dd1038`），仅作验证，不上传此本地包冒充正式包。GitHub正式构建仍强制原正式证书SHA256 `d725d104abff746179b854f5c4ab44427d141771e89f5eac799cf1b8f8aedee2`。实际版本生成函数验证previous65产生66、reserved70产生71，均为3.0.0+build编号；云端取运行时最新预留号，不手工承诺具体编号。

发布说明已明确新旧包名及数据独立，移除“同签名即可覆盖旧版本”的不完整描述。手机安装新包后需要重新导入书籍/配置，旧版及旧数据保留；不加入未验证的自动数据搬迁。

远端Git已接受develop与main至1d34200，发布源码提交095b2a7，满足main的Android Release自动触发条件。没有查询或持续监听Actions，不声称正式APK已产出。此补记为纯文档，不重复触发打包。
