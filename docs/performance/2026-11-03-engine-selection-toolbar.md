# 引擎阅读器选区工具条：第一性原理重构

## 现象与根因（同一个分裂）

引擎路径（EngineReaderScreen，EPUB/MOBI/PDF 主路径）用的是 **Android 原生 ActionMode 浮动工具栏**，
而应用里另一条路径（Compose 分页正文）早已有自绘气泡。五个问题来自这一个分裂：

1. **弹出慢** — 原生 ActionMode 要等 Chromium 完成长按→建选区→`startActionMode`→inflate 系统菜单；
   且 `selectionchange` 为了回传 CFI / before / after / sourceText 要遍历整篇文档文本节点，
   重负载和气泡出现串在一条链上。
2. **标记没有色盘** — ActionMode 点“标记”直接用上一次的颜色落库，无选择 UI。
3. **划线=标记** — 同样直接落库，没有样式选择。`UnderlineStyle(STRAIGHT/WAVY)` 在引擎路径完全断链：
   `ReaderDecoration` 只有 `underline: Boolean`，host.js 固定画 CSS 直线。
4. **丑** — 系统原生浮动工具栏，不跟随主题，白底蓝字、无图标。
5. **编辑慢** — `openEditor` 串行调用 3 次 `sourceAnchor`，每次 JS round-trip +
   `archive.text(index)`（ZIP 解压 + Jsoup 解析整章 XHTML），其中两次是同一表达式的重复求值。

## 改造原则

选区→气泡必须是**本地即时反馈**，与“把选区变成可持久化锚点”这条慢链路解耦。

## 方案与实测结论

### 1. 选区即时回传（需求 1）
host.js `selectionchange` 拆两段：
- 立刻 `send('selectionLive', { index, text, rect })` — 只读一次 `getBoundingClientRect()`。
- 120ms 静默去抖后再回传重负载 `selection`（cfi / before / after / sourceText）。

### 2. 保留 ActionMode、清空其菜单（需求 4，设备实测纠正了原假设）
**两次实测否定了“拒绝 ActionMode”这条路**：
- `startActionMode` 返回 null → Chromium 把整段选区连同手柄一起撤销，选中高亮消失。
- `onCreateActionMode` 返回 false → 同样撤销选区。

结论：**选区归 Chromium 的 DOM 所有，ActionMode 被拒就会连带销毁选区。**
可行做法是接受 ActionMode、清空其菜单项，改由自绘弹层呈现：

- `startActionModeForChild` 必须一并覆盖：Chromium 的选区在 iframe 子视图中，
  请求从这个重载进入，只覆盖 `startActionMode` 时系统工具栏原封不动（设备日志已证）。
- **菜单必须彻底清空（`menu.clear()`），一条我方条目都不留。** 这一步是"白色系统浮框"消失的关键：
  Android 只有在 ActionMode 菜单有内容时才绘制它的浮动容器，那个容器就是白框本身。
  先前"删掉系统项、加回自己的项"的做法，等于强制容器必须存在来承载我方条目，白框因此一直在。
  `onCreateActionMode` 与 `onPrepareActionMode` 都要 clear（platform 每次 prepare 前会重新填充），
  且必须 `return true` 以保住 ActionMode 与选区手柄。
  该做法与上游 ERead 的 `EbookReaderSurface.selection()` 一致。
- 菜单为空后不再需要任何逐帧清理——从未放入内容，也就没有内容需要反复擦除。

### 3. 标记色盘 + 划线独立样式（需求 2、3）
- 弹层内“标记”“划线”各进二级面板：色盘（黄/绿/蓝/粉）+ 划线样式（直线/波浪）。
- `ReaderDecoration` 增加 `wave: Boolean`（engine 模块看不到 app 的 `UnderlineStyle`）。
- host.js `::highlight()` 用 `text-decoration-style: wavy|solid`；**纯划线不再加背景色**，
  否则和标记视觉无法区分。
- 设备实测：绿色波浪线正确渲染在选中文字下方。

### 4. 视觉与动效（需求 4 追加）
- 深色胶囊（`#23252B`）、18dp 圆角、1px 白色 10% 描边、18dp 阴影：
  浮在任意纸色上都成立，读起来是系统浮层而不是书的一部分。
- 每个动作：图标 + 10.5sp 标签；标记图标用暖黄强调色。
- 入场：`scale 0.86→1` + spring（damping 0.62 / stiffness 900），
  动作按 26ms 步进错峰（stagger）淡入缩放。
- 步骤切换用 `Crossfade` + `animateContentSize`（不用 `AnimatedContent`：后者在固定宽容器内会测量成 0 宽）。
- 划线样式选择器按明/暗双配色（`onDark`），笔记弹窗仍是浅色。
- 选区着色改成低饱和琥珀（`rgba(240,186,90,.34)`），替换 Chromium 默认灰蓝。

### 5. 编辑提速（需求 5）
- `openEditor` 的 3 次串行 `sourceAnchor` → 2 次并行（去重 + `async/awaitAll`）。
- `EpubArchive.text()` 加有界 LRU（archive 不可变，安全）。
- `EpubTextEditor.read()` 加按 (path, length, mtime, href) 的缓存。
- 打点：`EreadPerf` 输出 `editorAnchor` / `editorReady`。

**设备实测（模拟器，重复 3 次）**：`editorAnchor` 241ms / 194ms / 173ms；
`editorReady`（含整章读取+解析）164ms。均低于 500ms 目标。

## 验证证据

模拟器 Pixel_9a（Android API 36）实机操作：
1. 长按正文 → 仅出现深色自绘弹层，系统 Translate/三点菜单已消失。
2. 点“标记” → 深色二级面板显示四色盘。
3. 点“划线” → 显示「返回 / 直线 / 波浪 / 四色」。
4. 选波浪+绿色 → 正文渲染出绿色波浪线。
5. 点“编辑” → 编辑弹窗打开，`editorAnchor` = 173–241ms。

## 未覆盖

- 未在真机（非模拟器）验证手感与帧率；模拟器只证明行为正确，不证明 jank 为 0。
- 菜单清空策略依赖 platform 不再向已清空的菜单追加可见项；已在 API 36 模拟器确认系统框与
  Translate 项均不出现，但未覆盖所有厂商 ROM。
- 超长单资源 MOBI 冷开慢的问题不在本轮范围。


---

# 附：MOBI 单资源长书打不开（龙族）

## 现象
《龙族全套共七册龙族前传.mobi》9.4MB，导入后加载异常久，进入正文完全卡死，无法点击或翻页。
其余书（含其他 MOBI）都正常。

## 根因（已量化）
解包该书：

| 项 | 值 |
|---|---|
| 压缩 | PalmDOC |
| 解压后文本 | 9,187,252 字节 / 4,846,645 字符 |
| `mbp:pagebreak` 分章标记 | 156 处 |
| `filepos` 内链 | 399 处 |
| libmobi 输出的 xhtml 资源数 | **1** |

`EpubPackager` 的 spine 完全照抄 libmobi 生成的 OPF，代码里没有任何按 `mbp:pagebreak`
拆分的逻辑，于是 156 个章节标记全部失效，整本书变成**一个 486 万字符的 xhtml**。
阅读器打开时要一次性解析 + 排版全部正文，主线程被占满，所以既慢又卡死。

这本书特殊不在格式，而在**它的 MOBI 把七册正文放在同一个文本流里**，libmobi 也就只还原出
一个资源。其他 MOBI 内部本来就有多个 resource，spine 天然是多章。

## 方案（对齐 foliate-js）
foliate-js 在读取阶段按同一个标记切分：

```js
const mbpPagebreakRegex = /<\s*(?:mbp:)?pagebreak[^>]*>/gi
this.#sections = [0].concat(Array.from(str.matchAll(mbpPagebreakRegex), m => m.index))
    .map((start, i, a) => ({ raw: array.subarray(start, a[i+1] ?? array.length) }))
```

我们在**转换阶段**做同样的事，把结果固化成正常的 EPUB 多章 spine：

- 解析前按 `<mbp:pagebreak>` 切分 HTML（`splitOnPagebreaks`）。
- 每段独立走原有规范化，生成 `content-N.xhtml`。
- `spliceSplitParts` 用生成的章节替换 manifest/spine 里的原单项，保持阅读顺序，
  并同步 `orderedItems`（导航构建会遍历它）。
- `filepos` 是**解压后字节偏移**，不是字符下标（中文 UTF-8 一字三字节，两者差约 1.9 倍），
  所以按字节区间把每个偏移映射到所属章节，重写成 `content-N.xhtml#filepos<offset>`，
  并在该章开头插入对应锚点。
- 单段不拆分时走原路径，普通 EPUB/MOBI 完全不受影响。

## 顺带修掉的既有缺陷
这本书的文本流有字节损坏（NUL、`\ufffd`、`fon2ptustify` 这类标签名粘连），原代码直接失败：

- `stripControlPadding`：清除 MOBI 记录边界留下的 NUL/C0/替换字符，否则 jsoup 序列化成
  非法的 `&#x0;`。
- 属性名白名单（`VALID_ATTRIBUTE`）：损坏字节会在属性位置留下值片段，产生 `2pt=`、`ustify=`
  这类垃圾属性，使 XHTML 无法解析。
- `sanitizeTagNames`：把 XML 不接受的标签名降级为 `span`，保住其中文字而不是丢内容。

## 实测（真实书籍数据）
| 指标 | 修复前 | 修复后 |
|---|---|---|
| 正文资源数 | 1 | **150** |
| 最大单资源 | 4,846,645 字符 | **274KB** |
| 平均单资源 | — | 66KB |
| 转换耗时 | — | **2.2s** |
| 跨章内链 | 全部失效 | **391 条，断链 0** |

## 未覆盖
- 未在真机验证滚动/翻页手感与首屏时间；以上是转换产物与结构证据。
- 字节损坏的那几处（`fon2ptustify` 等）原文已不可恢复，只能降级为无样式 span。
- 依赖 libmobi 把 `mbp:pagebreak` 保留在输出 HTML 中；若某个版本改写该标记，切分会退化为单资源
  （此时行为与修复前一致，不会更糟）。
