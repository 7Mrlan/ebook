# UI 质感专项：kubai-design-tips 033 / 032 / 027 / 014 全 App 审查与修复

2027-01-01，按用户授权在 develop 上实施（base `01b5141`，成稿 `develop` 顶部合并提交）。

## 做了什么

只用 kubai-design-tips 的四期做全 App UI 质感审查（4 个只读 worker 分片），产出 18 条合并问题表后按行修复：

- **033 Crowded layouts**：`ReaderSettingSection` 去边框（只留填充）；阅读器标注列表改分割线行；语音引擎三件套并成一个选择器；云备份卡收成单主按钮 + 菜单解绑；书籍详情 10 行 `Label:value` 改两列事实块；阅读器底栏 5 个等权动作收成 3 + 更多（界面/设置/跟随朗读进菜单）；选区工具条 6 个动作收成 3（笔记/标记/划线）+ 更多（编辑/角色/复制）；界面设置的字体行把互斥选项、加粗开关、全部字体拆开。
- **032 Scroll bars**：新增共享 `AppScrollThumb`（LazyList/Scroll/LazyGrid，叠层不占宽，可拖，可选刻度与拖动气泡），接入设置/界面设置/阅读面板/书库网格/目录/搜索/阅读页；目录部头不再吞纵向拖动（手势收到箭头）；删、筛、搜索等列表的 `animateItem` 补齐。
- **027 Elastic entrances**：`MotionTokens` 新增 overlay / popup / selection / panelSwap 系列 token（含 `EaseIn`、`EaseOutQuint`），并改 `docs/interface-continuity-spec.md`；两个 `Dialog`、标注气泡、导航幕布、子页过渡、tab 切换、图片预览、选区工具条接入统一 token 与 `LocalAppMotionEnabled && !LocalAppEinkMode` 门控。
- **014 Card delete**：新增 `DeleteEffect`（Blocks 离场 + 降级），书架单本删除接入（快照先于删数据，失败回退淡出）；本地删除即时生效；加 undo（15s 窗口，snackbar 撤销，先落盘、文件删除推迟到提交点；云删除不参与）；批量删除混合场景提示说明。

## 评审

合并后对四个方向各开一个只读 reviewer，发现 1 个条件写反（`CloudAccountMore(enabled = busy)`）、1 个全屏面板整窗缩放、1 个 tab 退场中途打断会卡在半透明、1 个手写 spring 等；修复轮 9 个 worker 逐文件修完后再次编译通过。剩余未做项见下。

## 验证

- `./gradlew :app:compileDebugKotlin :app:lintVitalRelease :app:assembleRelease` 通过（JDK 21 / SDK 37 / AGP 9.4）。
- 新增 9 个 JVM 单测 `app/app/src/test/java/com/eyue/reader/ui/AppScrollThumbTest.kt`（几何夹取、缓动、平均项高冻结、刻度抽稀、activeMark 唯一匹配），`:app:testDebugUnitTest` 通过。
- 设备观感、帧时间、手势（滚动条拖动 / 选区工具条菜单在 popup 内）**未**在真机验证；按 AGENTS.md 设备验收归设计者。

## 已知边界 / 后续

- `ReaderScreen` 旧底栏仍是 5 个动作，未与 `EngineReaderChrome` 的 3+更多统一（已留 TODO 注释）。
- ReaderSelectionSheet 的 `animateContentSize` 仍为 size 动画（已 token 化），与规范 §3「只做 transform/alpha」有出入；删掉会宽度跳变。
- 搜索列表分组头未做 sticky。
- 规范 §3.1 与 `reducedOr` 关于减弱动效「snap 还是 150ms 淡入」的文本有冲突，暂按现有 `reducedOr → snap` 执行。
