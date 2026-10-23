# 关于、更新来源与 GitHub 自动发布

基于已提交的正式版 `15fcae5` 实施，未混入当前工作区的阅读引擎改造，未修改 design/。

“关于”的作者入口和页面已删除；更新检查、下载、更新日志及问题反馈统一到 `7Mrlan/ebook`。百度/夸克更新字段、解析和按钮已删除，当前两份更新清单与下载说明移除网盘。上游许可证、版权和历史发布记录保留。

用户最终确认仅自用，仓库已恢复为私有。默认“检查更新”直接打开浏览器的 GitHub 最新 Release，复用浏览器登录会话，不在 APK 中嵌入 GitHub Token、Cookie 或账号密码；更新日志也指向同仓库。既有更新清单解析器保留当前仓库 URL 与大小/取消限制，但不再由默认私有更新入口匿名调用。清单供 CI 版本递增使用。

main 的应用或发布代码推送触发 Android Release，定向测试后使用原正式身份签名，核对包名、版本、不可调试与证书。APK、SHA256、update.json 全部上传草稿后公开，再同步两份清单。版本号由脚本统一计算，包含失败草稿的编号预留；旧源码重跑不能覆盖新代码，发布前后允许纯文档和清单同步提交，避免有效的排队构建被自动清单提交阻断。Secrets 已配置；密钥未写入仓库或日志。

本地验证：

- 更新客户端回归先执行负对照：5 例中 3 例因当前源码仍指向旧仓库而失败；修改后 5 例全过。
- 设置导航既有回归调整后 13 例全过，覆盖日志入口、更新结果、无发布信息、失败后重试及已有设置导航。共 18 个 Android 用例，0 失败/错误/跳过。
- 发布元数据与真实临时 Git 仓库边界回归 7 例全过。草稿编号预留和文档/清单前进先观察失败，再完成实现。
- `actionlint .github/workflows/android-release.yml` 与 `git diff --check` 通过。
- 使用 versionCode41、versionName `1.9.11+build.41` 覆盖参数执行 assembleRelease 成功；APK 元数据一致，正式证书 SHA256 `d725d104abff746179b854f5c4ab44427d141771e89f5eac799cf1b8f8aedee2` 验证成功。

验证命令：从 app/ 执行 `./gradlew :app:testDebugUnitTest --tests '*AppUpdateClientRobolectricTest' --tests '*SettingsNavigationRobolectricTest' :app:assembleRelease -PreleaseVersionCode=41 -PreleaseVersionName=1.9.11+build.41 --console=plain`；仓库根执行 `python3 -B -m unittest discover -s scripts -p 'test_*.py'`。

发布前独立只读复审发现旧 run 回滚与跨 SHA 草稿复用，均按上述边界修复；随后修复只比较 SHA 造成文档推进阻断发布的问题。首个完整云端运行 39941247708 成功，已发布 v1.9.11+build.41 的正式 APK、SHA256、update.json，并自动提交更新清单。最初 SDK Action 默认 tools 包已下架，明确 packages: platform-tools 后通过。随后私有浏览器入口修正已通过第二轮完整工作流 39943027624，自动发布 v1.9.11+build.42 并同步清单。没有运行完整测试，没有进行设备端 GitHub 下载及覆盖安装验收。


私有更新入口回归先复现“点击后没有打开浏览器”，再修复默认分支；安装包版本名读取同步修正为 output-metadata.json，避免 Gradle 版本覆盖参数使本地打包脚本生成空版本文件名。macOS 正式打包脚本实跑成功，输出 ERead-1.9.11+build.41-release.apk；PowerShell 同步改为读取相同构建元数据，未在 Windows 运行。

私有入口修正后定向回归为 19 个 Android 用例（更新解析5、设置导航14），0失败/错误/跳过；versionCode42、versionName1.9.11+build.42 正式签名构建成功。发布脚本7例与actionlint再次通过。


最终发布：[v1.9.11+build.42](https://github.com/7Mrlan/ebook/releases/tag/v1.9.11%2Bbuild.42)，源码 f8403f9，Android code42。APK 79,153,957 bytes，SHA256 `07c9b027fa7949bc05e99fd031a08660dc242a00df6f43f572577bf040908f46`。通过 GitHub 下载后重新验证 SHA256、包名、版本、非 debuggable 和原正式签名。登录 Chrome 的 latest 页面已跳转本版，附件列表经同一浏览器会话读取返回 HTTP200 并包含实际 APK；未进行 Android 设备覆盖安装。仓库最终确认 PRIVATE。两份清单已由 Actions 自动更新为42。详细证据见 [验证摘要](artifacts/github-updates/local-validation.json)。
