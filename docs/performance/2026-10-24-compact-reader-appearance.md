# 阅读外观面板压缩与 2.0.0 正式版

日期：2026-10-24。状态：面板已压缩并通过设置面板回归测试；设备端视觉与手感仍待本人实机验收，本轮未启动模拟器或实机、未录屏。

## 目标与判断

用户给出两张截图：v1.9.11 的紧凑面板与 2.0.0-rc.2 的「阅读外观」面板，反馈是「有设计感但滑动太多」。rc2 的问题不是控件本身，而是每个控件都额外占了一行：滑块上方单独一行标签与数值、开关整行 56dp、字体先一行入口再一行选项、背景图片与导入各占一行。压缩的做法是把这些「第二行」并回主行，保留 rc2 的分组、选中态与三主题视觉，不改成另一套设计。

## 改动

- `ReaderAdjustableSlider`：单行「标签 · − · 轨道 · + · 数值」，行高 40dp（原为标签行 28dp + 轨道行 48dp ≈ 88dp）。拖动仍是「松手才提交」，点按轨道仍不改变数值。
- `ReaderSettingPrimitives`：分区标题与分隔线间距收紧（标题下 10→6dp、分区下 16→10dp）；选项按钮 48→34dp；开关行/动作行 56→40dp；`ReaderSettingSection` 增加 `trailing`，用于把夜间开关放进「纸张与亮度」标题行；新增 `ReaderSettingRow`（可换行的芯片行）与 `ReaderSettingOptions`（等宽分段行）。
- `ReaderInterfaceSettings`：字体 6 款与「加粗」「全部字体」合并为两行芯片（原来是一行入口 + 一行 3 个芯片 + 一行加粗开关）；「简繁」内联为等宽分段；背景与「导入图片」同排；亮度自动按钮 48→30dp。
- `ReaderThemeProfiles`：配置缩略图 96×92 → 84×78，副标题并入标题行右侧「长按管理」。（2.0.1 又改为芯片行，见下）

## 2.0.1：配置行改芯片

2.0.0 的配置卡仍占 ~127dp：一个 52dp 高的封面里重复画「阅」加两条假文字，下面再放名称，信息量只有「叫什么、什么底色」。2.0.1 换成一行芯片：

- 每项 = 13dp 纸张色块 + 配置名 + 选中对勾，高 34dp，与其他选项行同高；「长按管理」时芯片内追加一个 26dp 删除热区，右侧标题行显示「完成」。
- 「新建」从 56×78 的描边方块改成 primary 色的「＋ 新建」芯片，固定在滚动行右侧，不再被滚动截断。
- 当前配置自动滚动到可见位置（`requestScrollToItem` 在下一帧测量时生效，管理态芯片变宽后仍能对准）；可滚动的一侧加 20dp 渐隐，避免出现「半个卡片」的错觉。
- 不再解码配置封面位图（原先为了 52dp 的缩略图要走 `BitmapLoader`），这一行的布局与绘制都变轻，但没有做帧时间或内存测量。

| 位置 | rc.2 | 2.0.0 | 2.0.1 |
| --- | --- | --- | --- |
| 面板总高 | 1808dp | 977dp | 933dp（−48%） |
| 「文字与排版」起始 | 318dp | 226dp | 182dp |
| 「纸张与亮度」标题 | 993dp | 572dp | 529dp |

## 测量（Robolectric 渲染，393dp 宽，点阵皮肤）

| 位置 | rc.2 | 2.0.0 |
| --- | --- | --- |
| 面板总高 | 1808dp | 977dp（−46%） |
| 「文字与排版」起始 | 318dp | 226dp |
| 「简繁」行底部 | 932dp | 506dp |
| 「下边距」行底部 | 1808dp | 977dp |

半屏弹窗（426dp）首屏可见：rc.2 只有 3 个滑块；2.0.0 为「配置 + 字号 + 字体 + 行距 + 段距」。这些是 Compose 的 dp 布局高度，不是帧时间或真机滚动性能。

## 验证

- 把 HEAD（v2.0.0-rc.2）用 `git archive` 导到独立目录，另拷一份打上本轮补丁，两边各跑一次，避免与同工作树内的导入索引改动互相影响。
- `ReaderCompactSettingsRobolectricTest`：基线 4 个失败 → 本轮 15/15 通过。顺带修正三处过期断言（`导入字体`、`正在编辑 配置1`、滚动锚点改用 `reader_new_theme`）。
- `CloudBookCoverRobolectricTest`(2)、`ReaderBookPageIndexRobolectricTest`(2)、`ReaderNarrationInteractionRobolectricTest`(多个) 的失败在未改动的基线上完全相同，属 rc2 既有问题，与本轮无关。
- 正式版构建：`EREAD_VERIFY_RELEASE=0 ./scripts/build-release.sh` 成功，132 tasks，含 `lintVitalRelease`；未跑全量单测，理由同上（既有失败与本轮无关，且本轮只改设置面板）。

## 产物

- `release/android/ERead-2.0.0-release.apk`，versionCode 43，versionName 2.0.0，minSdk 28 / targetSdk 37，148079749 字节，SHA-256 `6196822477182eedf224e8f07fa95d3f21d1e27955fdd90cb8533d94391b1f74`。
- `release/android/ERead-2.0.1-release.apk`，versionCode 44，versionName 2.0.1，148040101 字节，SHA-256 `ed29e1fbb9bedfa85f5687845cb3cc85c9f5c50f645bad1ff877a4ae84622dae`。
- 两次构建的签名证书 SHA-256 均为 `d725d104abff746179b854f5c4ab44427d141771e89f5eac799cf1b8f8aedee2`，与 RC1/RC2 一致，可覆盖安装。
- 2.0.1 的安装包由 `git archive HEAD` 导出的干净目录构建，避免把同工作树里另一会话未提交的性能追踪代码打进正式包。

## 仍然有效的问题

- 设备端视觉、触摸、选区、仿真翻页与帧率未验收；`docs/performance/2026-10-23-modern-engines.md` 中列出的 Readium #745/#746/#761 仍待真机确认。
- 应用内「检查更新」的清单地址与 URL 白名单仍写死 `byonesheart/ERead`；本仓库为私有仓库，raw 清单不可匿名读取。本轮只更新了 `update.json` 内容，未改这份策略，需要单独决定。
- 网盘（百度、夸克）里的安装包未同步到 2.0.0，`update.json` 的 `mirrors` 仍指向旧包。
