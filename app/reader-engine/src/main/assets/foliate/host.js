// 阅读器宿主桥。Kotlin 侧通过 window.eread 驱动，事件经 EreadBridge.post(type, json) 回传。
// 约定：默认不注入任何覆盖样式，出版方 CSS 原样生效；只有用户在设置里改了字号/主题，
// Kotlin 才会把一段 CSS 传进来（setStyle），并且这段 CSS 只在显式覆盖时才包含 !important。
import './view.js'
import { makeNativeBook } from './native-loader.js'

const bridge = window.EreadBridge
const send = (type, payload) => {
  try { bridge?.post(type, JSON.stringify(payload ?? {})) } catch (_) { /* 宿主已销毁 */ }
}

const view = document.createElement('foliate-view')
document.body.append(view)

// 视口尺寸用像素写死：WebView 里 100vh / 百分比高度会算成 0，foliate 随即按 0 分栏出空白页。
function sizeHost() {
  view.style.cssText = 'display:block;position:fixed;left:0;top:0;background:transparent;' +
    `width:${window.innerWidth}px;height:${window.innerHeight}px;`
}
sizeHost()
window.addEventListener('resize', sizeHost)

let styleCss = ''
let conversion = 'ORIGINAL'
let dictionary = null
let decorations = []
let archiveLoader = null
const transformedBooks = new WeakSet()
const attached = new WeakSet()
const painted = new Set()

// ---- 简繁转换 ------------------------------------------------------------

// 词表由 Kotlin 从 assets/opencc 编译成「首字 → [[词组, 替换], …]」，只包含等长映射，
// 因此替换后字符偏移不变，CFI 与批注位置在两种字形之间通用。
async function loadDictionary(mode) {
  if (mode === 'ORIGINAL') { dictionary = null; return }
  try {
    const response = await fetch('/opencc/' + (mode === 'SIMPLIFIED' ? 'TS' : 'ST'), { cache: 'force-cache' })
    dictionary = response.ok ? await response.json() : null
  } catch (_) { dictionary = null }
}

function convertText(value) {
  if (!dictionary) return value
  let result = ''
  for (let i = 0; i < value.length;) {
    const bucket = dictionary[value.charAt(i)]
    let replacement = null
    let consumed = 1
    if (bucket) {
      for (const pair of bucket) {
        if (value.startsWith(pair[0], i)) { replacement = pair[1]; consumed = pair[0].length; break }
      }
    }
    result += replacement === null ? value.charAt(i) : replacement
    i += consumed
  }
  return result
}

/**
 * 在 HTML 字符串阶段转换，而不是入库后改 DOM：foliate 的分页发生在资源加载之后，
 * 只有在这之前换掉文本，第一次排版用的就是目标字形，不会出现「先按原文分页再跳一下」。
 * 整段（而非单个文本节点）转换是为了保住「头发 → 頭髮」这类跨内联标签的词组匹配。
 */
function convertHtml(html) {
  let doc
  try {
    doc = new DOMParser().parseFromString(html, 'application/xhtml+xml')
    if (doc.querySelector('parsererror')) doc = null
  } catch (_) { doc = null }
  if (!doc) {
    try { doc = new DOMParser().parseFromString(html, 'text/html') } catch (_) { return html }
  }
  const root = doc.body ?? doc.documentElement
  if (!root) return html

  const walker = doc.createTreeWalker(root, NodeFilter.SHOW_TEXT)
  const groups = []
  let node
  while ((node = walker.nextNode())) {
    const parent = node.parentElement
    if (!parent || parent.closest('script,style,head,title')) continue
    const block = parent.closest('p,h1,h2,h3,h4,h5,h6,li,blockquote,figcaption,dt,dd,div,section,article,body')
    const last = groups[groups.length - 1]
    if (!last || last.block !== block) groups.push({ block, nodes: [node] })
    else last.nodes.push(node)
  }
  for (const group of groups) {
    const source = group.nodes.map(textNode => textNode.nodeValue).join('')
    const converted = convertText(source)
    if (converted === source) continue
    let offset = 0
    for (const textNode of group.nodes) {
      const length = textNode.nodeValue.length
      textNode.nodeValue = converted.slice(offset, offset + length)
      offset += length
    }
  }
  return new XMLSerializer().serializeToString(doc)
}

function installTransform() {
  const target = view.book?.transformTarget
  if (!target || transformedBooks.has(target)) return
  transformedBooks.add(target)
  target.addEventListener('data', event => {
    if (conversion === 'ORIGINAL' || !dictionary) return
    const detail = event.detail
    if (!/xhtml|html/i.test(String(detail.type ?? ''))) return
    detail.data = Promise.resolve(detail.data)
      .then(data => (typeof data === 'string' ? convertHtml(data) : data))
      .catch(() => detail.data)
  })
}

// 已生成的 blob 里是转换前的文本，改字形只能让 foliate 重新走一遍加载。
async function switchConversion(mode) {
  conversion = mode
  await loadDictionary(mode)
  const book = view.book
  if (!book) return
  const cfi = view.lastLocation?.cfi
  try {
    view.close()
    book.clearCache?.()
    await view.open(book)
    installTransform()
    if (typeof currentScroll === 'boolean') view.renderer?.setAttribute('flow', currentScroll ? 'scrolled' : 'paginated')
    if (cfi) await view.goTo(cfi)
    else await view.goToTextStart()
  } catch (error) {
    send('error', { message: String(error?.message ?? error) })
  }
}

// ---- 样式 ----------------------------------------------------------------

function applyStyles() {
  const renderer = view.renderer
  if (!renderer) return
  try { renderer.setStyles(['', styleCss]) } catch (_) { /* 布局尚未完成，load 事件后会再试 */ }
}

// ---- 选区与点击 ----------------------------------------------------------

function attach(doc, index) {
  if (!doc || attached.has(doc)) return
  attached.add(doc)

  doc.addEventListener('click', event => {
    const selection = doc.getSelection?.()
    if (selection && !selection.isCollapsed) return
    const target = event.target instanceof Element ? event.target : null
    const image = target?.closest('img, svg image')
    if (image && !image.closest('a')) {
      event.preventDefault()
      const raw = image.currentSrc || image.getAttribute('src') || image.getAttribute('xlink:href') || ''
      let src = raw
      try { src = new URL(raw, doc.baseURI).href } catch (_) { /* 保留原值 */ }
      send('image', { src, alt: image.getAttribute('alt') || '' })
      return
    }
    // 分页器自己负责触摸滑动翻页；这里只把点击位置交给宿主做工具栏显隐与翻页区判断。
    send('tap', {
      x: event.clientX / Math.max(1, doc.documentElement.clientWidth),
      y: event.clientY / Math.max(1, doc.documentElement.clientHeight),
    })
  }, true)

  doc.addEventListener('selectionchange', () => {
    const selection = doc.getSelection?.()
    if (!selection || selection.isCollapsed) return
    const text = selection.toString().trim()
    if (!text) return
    const range = selection.getRangeAt(0)
    let cfi = ''
    try { cfi = view.getCFI(index, range) } catch (_) { /* CFI 计算失败则只回传文本 */ }
    // 批注要能在换引擎后仍然定位：把选区前后的原文一起带回去，重开书时按上下文重新找位置。
    let before = ''
    let after = ''
    try {
      const pre = doc.createRange()
      pre.selectNodeContents(doc.body)
      pre.setEnd(range.startContainer, range.startOffset)
      before = pre.toString().slice(-40)
      const post = doc.createRange()
      post.selectNodeContents(doc.body)
      post.setStart(range.endContainer, range.endOffset)
      after = post.toString().slice(0, 40)
    } catch (_) { /* 跨节点选区偶发，缺上下文不影响本次标注 */ }
    send('selection', { text, cfi, index, before, after })
  })
}

// ---- 批注（CSS Custom Highlight API）------------------------------------

function textIndex(doc) {
  // 把 body 内的连续文本拼成一条字符串，并记下每个节点的区间，供按偏移量还原 Range。
  const walker = doc.createTreeWalker(doc.body, NodeFilter.SHOW_TEXT)
  const nodes = []
  let text = ''
  let node
  while ((node = walker.nextNode())) {
    const parent = node.parentElement
    if (!parent || parent.closest('script,style')) continue
    nodes.push({ node, start: text.length, end: text.length + node.nodeValue.length })
    text += node.nodeValue
  }
  return { text, nodes }
}

function rangeAt(doc, start, end) {
  const walker = doc.createTreeWalker(doc.body, NodeFilter.SHOW_TEXT)
  const range = doc.createRange()
  let offset = 0
  let started = false
  let node
  while ((node = walker.nextNode())) {
    const length = node.nodeValue.length
    if (!started && start < offset + length) { range.setStart(node, start - offset); started = true }
    if (started && end <= offset + length) { range.setEnd(node, end - offset); return range }
    offset += length
  }
  return null
}

function findRange(doc, decoration) {
  const needle = decoration.highlight
  if (!needle) return null
  const { text } = textIndex(doc)
  const before = decoration.before || ''
  const after = decoration.after || ''
  let best = -1
  let bestScore = -1
  let offset = text.indexOf(needle)
  while (offset >= 0) {
    // 用前后文给候选打分：同一句话重复出现时，只有上下文对得上的那个才是原批注位置。
    let score = 0
    if (before) {
      const previous = text.slice(Math.max(0, offset - before.length), offset)
      if (previous.endsWith(before)) score += before.length
    }
    if (after) {
      const next = text.slice(offset + needle.length, offset + needle.length + after.length)
      if (next.startsWith(after)) score += after.length
    }
    if (score > bestScore) { best = offset; bestScore = score }
    offset = text.indexOf(needle, offset + 1)
  }
  if (best < 0) return null
  return rangeAt(doc, best, best + needle.length)
}

function cssColor(argb) {
  const value = argb >>> 0
  return `rgba(${(value >>> 16) & 255},${(value >>> 8) & 255},${value & 255},${((value >>> 24) & 255) / 255})`
}

function paintDecorations() {
  const contents = view.renderer?.getContents?.() ?? []
  if (!contents.length) return
  const { doc } = contents[0]
  const highlights = doc.defaultView?.CSS?.highlights
  if (!highlights) return

  for (const name of painted) highlights.delete(name)
  painted.clear()

  let css = ''
  for (const decoration of decorations) {
    const range = findRange(doc, decoration)
    if (!range) continue
    const name = 'eread-' + String(decoration.id).replace(/[^a-zA-Z0-9_-]/g, '')
    const color = cssColor(decoration.color ?? 0x33FFC800)
    highlights.set(name, new doc.defaultView.Highlight(range))
    painted.add(name)
    css += `::highlight(${name}){background-color:${color};` +
      (decoration.underline ? `text-decoration:underline;text-decoration-color:${color};` : '') + '}'
  }

  let style = doc.getElementById('eread-decoration')
  if (!style) {
    style = doc.createElement('style')
    style.id = 'eread-decoration'
    doc.head.append(style)
  }
  style.textContent = css
}

// ---- 事件 ---------------------------------------------------------------

view.addEventListener('load', () => {
  applyStyles()
  for (const content of view.renderer?.getContents?.() ?? []) attach(content.doc, content.index)
  paintDecorations()
})

let currentScroll = false

/** 跨章翻页的 ~200ms 主要是「现加载现排版」；提前把下一章解出成 blob，翻过去时直接用。 */
function prefetchAround(index) {
  const next = view.book?.sections?.slice(index + 1).find(section => section.linear !== 'no')
  archiveLoader?.prefetch(next?.id)
}

view.addEventListener('relocate', event => {
  const detail = event.detail ?? {}
  const index = detail.section?.current ?? 0
  prefetchAround(index)
  send('relocate', {
    fraction: detail.fraction ?? 0,
    cfi: detail.cfi ?? '',
    index,
    href: view.book?.sections?.[index]?.id ?? '',
    title: detail.tocItem?.label ?? '',
  })
})

view.addEventListener('error', event => {
  send('error', { message: String(event.detail?.message ?? event.detail ?? '') })
})

// ---- 宿主 API ------------------------------------------------------------

window.eread = {
  close() {
    try { view.close() } finally { archiveLoader?.dispose(); archiveLoader = null }
  },
  async open(url) {
    try {
      archiveLoader = await makeNativeBook(url)
      await view.open(archiveLoader.book)
      installTransform()
      // view.open 只解析并建渲染器，真正的第一次排版发生在 init/goTo；不调这一步页面会一直空着。
      await view.init({ showTextStart: true })
      for (const content of view.renderer?.getContents?.() ?? []) attach(content.doc, content.index)
      send('ready', {
        title: view.book?.metadata?.title ?? '',
        sections: view.book?.sections?.length ?? 0,
      })
    } catch (error) {
      send('error', { message: String(error?.message ?? error) })
    }
  },

  next() { view.next() },
  prev() { view.prev() },

  /**
   * 兼容旧定位：cfi 优先，退化为「章节 + 章节内比例」。
   * foliate 的 view.goTo 只认 number / {fraction} / CFI / href，不认 {index, anchor}，
   * 而 SectionProgress 是私有的，所以这里按各章字节量自己折算成全书比例。
   */
  async goTo(json) {
    const target = JSON.parse(json)
    if (target.cfi) {
      try { await view.goTo(target.cfi); return } catch (_) { /* 旧 CFI 可能已失效，退回按章节恢复 */ }
    }
    const sections = view.book?.sections ?? []
    // Kotlin 侧可能传 -1 表示「没有章节下标」，这里必须当缺省处理，否则会直接 return 掉。
    let index = (typeof target.index === 'number' && target.index >= 0) ? target.index : null
    if (index == null && target.href) index = sections.findIndex(section => section.id === target.href)
    if (index == null || index < 0 || index >= sections.length) return
    const total = sections.reduce((sum, section) => sum + (section.size || 0), 0)
    if (!total) { await view.goTo(index); return }
    let before = 0
    for (let i = 0; i < index; i++) before += sections[i].size || 0
    const within = Math.min(0.999, Math.max(0, target.fraction ?? 0))
    await view.goTo({ fraction: (before + within * (sections[index].size || 0)) / total })
  },

  async goToFraction(fraction) {
    try { await view.goToFraction(fraction) } catch (_) { /* 未完成布局时忽略 */ }
  },

  setStyle(json) {
    const style = JSON.parse(json)
    const target = style.conversion ?? 'ORIGINAL'
    if (target !== conversion) void switchConversion(target)
    styleCss = style.css ?? ''
    if (typeof style.background === 'string') document.documentElement.style.background = style.background
    if (typeof style.scroll === 'boolean') {
      currentScroll = style.scroll
      try { view.renderer?.setAttribute('flow', style.scroll ? 'scrolled' : 'paginated') } catch (_) { /* 旧版本无此属性 */ }
    }
    applyStyles()
  },

  decorate(json) {
    decorations = JSON.parse(json) ?? []
    paintDecorations()
  },

  selection() {
    const contents = view.renderer?.getContents?.() ?? []
    if (!contents.length) { send('selection', { text: '', cfi: '' }); return }
    const doc = contents[0].doc
    const selection = doc.getSelection?.()
    const text = selection && !selection.isCollapsed ? selection.toString().trim() : ''
    let cfi = ''
    try { cfi = text ? view.getCFI(contents[0].index, selection.getRangeAt(0)) : '' } catch (_) { /* 同上 */ }
    send('selection', { text, cfi, index: contents[0].index })
  },

  clearSelection() {
    for (const content of view.renderer?.getContents?.() ?? []) content.doc.getSelection?.()?.removeAllRanges()
  },
}

send('hostReady')
window.addEventListener('pagehide', () => window.eread.close(), { once: true })
