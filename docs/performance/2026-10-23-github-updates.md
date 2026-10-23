# 关于、更新来源与 GitHub 自动发布

基于已提交的正式版 `15fcae5` 实施，未混入当前工作区的阅读引擎改造，未修改 design/。

“关于”的作者入口和页面已删除；更新检查、下载、更新日志及问题反馈统一到 `7Mrlan/ebook`。百度/夸克更新字段、解析和按钮已删除，当前两份更新清单与下载说明移除网盘。上游许可证、版权和历史发布记录保留。

手动检查仍使用匿名 GET、固定源、20 秒请求限制、512 KiB 响应限制和协程取消保护。只接受当前仓库的 HTTPS Release/APK，拒绝旧仓库、外部域、凭据、查询串、编码路径和路径穿越。更新日志页打开当前 GitHub Releases；下载链接交由浏览器和系统安装流程处理。

main 的应用或发布代码推送触发 Android Release，定向测试后使用原正式身份签名，核对包名、版本、不可调试与证书。APK、SHA256、update.json 全部上传草稿后公开，再同步两份清单。版本号由脚本统一计算，包含失败草稿的编号预留；旧源码重跑不能覆盖新代码，发布前后允许纯文档和清单同步提交，避免有效的排队构建被自动清单提交阻断。Secrets 已配置；密钥未写入仓库或日志。

本地验证：

- 更新客户端回归先执行负对照：5 例中 3 例因当前源码仍指向旧仓库而失败；修改后 5 例全过。
- 设置导航既有回归调整后 13 例全过，覆盖日志入口、更新结果、无发布信息、失败后重试及已有设置导航。共 18 个 Android 用例，0 失败/错误/跳过。
- 发布元数据与真实临时 Git 仓库边界回归 7 例全过。草稿编号预留和文档/清单前进先观察失败，再完成实现。
- `actionlint .github/workflows/android-release.yml` 与 `git diff --check` 通过。
- 使用 versionCode41、versionName `1.9.11+build.41` 覆盖参数执行 assembleRelease 成功；APK 元数据一致，正式证书 SHA256 `d725d104abff746179b854f5c4ab44427d141771e89f5eac799cf1b8f8aedee2` 验证成功。

验证命令：从 app/ 执行 `./gradlew :app:testDebugUnitTest --tests '*AppUpdateClientRobolectricTest' --tests '*SettingsNavigationRobolectricTest' :app:assembleRelease -PreleaseVersionCode=41 -PreleaseVersionName=1.9.11+build.41 --console=plain`；仓库根执行 `python3 -B -m unittest discover -s scripts -p 'test_*.py'`。

发布前独立只读复审发现旧 run 回滚与跨 SHA 草稿复用，均按上述边界修复；随后修复只比较 SHA 造成文档推进阻断发布的问题。云端 Actions 与首个自动 Release 状态在实际推送后补录。没有运行完整测试，没有进行设备端 GitHub 下载及覆盖安装验收。
