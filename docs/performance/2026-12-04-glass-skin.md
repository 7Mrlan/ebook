# 玻璃皮肤与连续性遗留修复

2026-12-04。用户要求处理连续性改造后冒出的四个缺陷，并新增一套能看出玻璃质感的皮肤。

## 四个缺陷的根因

- **导入面板标题与副标题重叠**：`StaggeredReveal` 用 `Box` 包内容，多个子项布局位置完全重合，`graphicsLayer` 的 6dp 位移只能稍微错开。改为 `Column` 直接子项，位移回到正常文档流。
- **漫画选中但下划线在小说**：占位用 `positionInParent` 取到的是各自 `Column` 内的局部坐标，两项几乎相同。改为 `boundsInWindow` 减去 Row 原点；首次测量直接 snap，避免从左上角飞入。
- **底部导航灰色横带**：Material 涟漪铺满整格 1/3，浅色纸面上就是一块灰罩。关掉 indication，改用玻璃按压高亮；divider 一并去掉。
- **书架宫格↔列表切换封面压住文字**：只切 `GridCells` 列数时 `animateItem` 让每个条目从旧位置飞过去，两个布局叠在一起。改为两套布局 `Crossfade`，`animateItem` 只留给同布局内的排序与过滤。

## 开书交接

撤掉封面飞升覆盖层（`BookCoverContinuation`）：它把书架 480×720 缩略图放大到全屏，既糊又被圆角裁断，与加载动画抢同一块区域。改为书架立即让位，阅读页守到首帧前显示 `ReaderLoadingSkeleton`；`preparingBehindLibrary` 参数随之删除。

## 封面缩略图

不再裁成固定 3:2 只留顶部，保留整张等比缩小；分辨率 480×720 提到 720×1080，JPEG 质量 85→92，像素格式 RGB_565→ARGB_8888。旧缩略图在启动升级时用原图重生成一次（`BitmapLoader.COVER_THUMBNAIL_VERSION`）。已导入书籍的旧封面文件不会自动清理，只在新生成后替换引用。

## 玻璃皮肤

- 新皮肤 `AppSkin.GLASS`：背景为静态柔光渐变（`GlassBackdrop`），玻璃着色降低到原文起步区间，导航与卡片才有颜色可透。阅读页不受影响；墨水屏下皮肤退回纸面。
- 与 `ThemeMode` 正交：皮肤管底色，浅色/深色/系统管明暗，两者可组合。
- 玻璃皮肤下导航与顶栏换 Kubai Icons 双色图标（MIT）：背面层为图标色与白 40/60 混合，正面层本色。
- 设置页：皮肤选择为两张预览卡；玻璃着色改为自绘细轨滑块（4dp 轨 + 16dp 圆钮），深浅两份独立保存。
- 书架状态筛选去掉灰色涟漪，改为等宽格 + 滑动胶囊。

## 验证与限制

- `:app:compileDebugKotlin`、`:app:lintVitalRelease` 通过。
- 本机 `:app:assembleRelease` 的 native 编译被公司加密软件拦截（clang 读到密文），正式包由 GitHub Actions 构建。
- 设备端观感、滚动帧时间与内存未测量；玻璃渐变为静态绘制，不随滚动重绘，但柔光层在部分 GPU 上的带宽开销未验证，不承诺帧率。
- 背景模糊与边缘折射未实现：Compose 无 backdrop-filter，且纸面/渐变背景下没有内容可折射。
