// 阅读器宿主桥。Kotlin 侧通过 window.eread 驱动，事件经 EreadBridge.post(type, json) 回传。
// 约定：默认不注入任何覆盖样式，出版方 CSS 原样生效；只有用户在设置里改了字号/主题，
// Kotlin 才会把一段 CSS 传进来（setStyle），并且这段 CSS 只在显式覆盖时才包含 !important。
import './view.js'
import { makeNativeBook } from './native-loader.js'
import { PagedTouchController } from './paged-touch.js'
import { applyReaderColors } from './reader-colors.js'
import { applyReaderTracking } from './reader-prose.js'

let manualContact = false, lastManualMotion = 0
// 选区稳定这么久之后才去算 CFI/前后文/原文。气泡不等它——它走 selectionLive。
const SELECTION_DETAIL_DELAY_MS = 120
const bridge = window.EreadBridge
const send = (type, payload) => {
  try { bridge?.post(type, JSON.stringify(payload ?? {})) } catch (_) { /* 宿主已销毁 */ }
}

const view = document.createElement('foliate-view')
document.body.append(view)

// 视口尺寸用像素写死：WebView 里 100vh / 百分比高度会算成 0，foliate 随即按 0 分栏出空白页。
function sizeHost() {
  // Resize must preserve the operation's pointer-events gate while it waits for layout/fonts.
  Object.assign(view.style, { display: 'block', position: 'fixed', left: '0', top: '0', background: 'transparent',
    width: `${window.innerWidth}px`, height: `${window.innerHeight}px` })
}
sizeHost()
window.addEventListener('resize', sizeHost)

let styleCss = ''
let conversion = 'ORIGINAL'
let dictionary = null
let decorations = []
let archiveLoader = null
let legacyMobiBlockLayout = false
const transformedBooks = new WeakSet()
const attached = new WeakSet()
const sourceTextByDocument = new WeakMap()
const appliedConversionByDocument = new WeakMap()
const paintedDocuments = new WeakMap()
const appliedStyles = new WeakMap()
const rendererHooks = new WeakSet()
const fixedInputs = new Map()
// 同一时刻只有一份活选区；记录它的文档和该文档的 pending 取消器，供跨文档拖动时互相让位。
let lastSelectionDocument = null
const selectionCancellers = new WeakMap()
let selectedFont = null
let requestedFont = null
const documentFonts = new WeakMap()

function selectFont(style) {
  const url = style.font ? style.fontUrl : null
  if ((requestedFont?.url ?? null) === (url ?? null)) return requestedFont
  // Preload the requested face without changing the committed document font. Chromium may
  // leave glyphs blank when a host-realm face is added to iframe font sets while still loading.
  requestedFont = url ? { url, face: new FontFace('ERead', `url(${JSON.stringify(url)})`) } : null
  if (requestedFont) {
    const font = requestedFont
    font.face.load().then(() => {
      if (!closed && requestedFont === font) openTiming('font-loaded')
    }).catch(() => {}) // The serialized operation awaits this same load and reports its failure.
  }
  return requestedFont
}
function bindFont(doc, font = selectedFont) {
  if (!doc?.fonts) return
  const previous = documentFonts.get(doc), face = font?.face
  if (previous === face) return
  if (previous) doc.fonts.delete(previous)
  if (face) { doc.fonts.add(face); documentFonts.set(doc, face) }
  else documentFonts.delete(doc)
}

// ---- 简繁转换 ------------------------------------------------------------

// 词表由 Kotlin 从 assets/opencc 编译成「首字 → [[词组, 替换], …]」，只包含等长映射，
// 因此替换后字符偏移不变，CFI 与批注位置在两种字形之间通用。
const dictionaries = new Map()
async function loadDictionary(mode) {
  if (mode === 'ORIGINAL') return null
  if (!dictionaries.has(mode)) {
    const request = fetch('/opencc/' + (mode === 'SIMPLIFIED' ? 'TS' : 'ST'), { cache: 'force-cache' })
      .then(response => { if (!response.ok) throw new Error('简繁词表不可用'); return response.json() })
      .catch(error => { dictionaries.delete(mode); throw error })
    dictionaries.set(mode, request)
  }
  return dictionaries.get(mode)
}

function convertText(value, sourceDictionary = dictionary) {
  if (!sourceDictionary) return value
  let result = ''
  for (let i = 0; i < value.length;) {
    const bucket = sourceDictionary[value.charAt(i)]
    let replacement = null
    let consumed = 1
    if (bucket) {
      for (const pair of bucket) {
        if (pair[0].length === pair[1].length && value.startsWith(pair[0], i)) {
          replacement = pair[1]; consumed = pair[0].length; break
        }
      }
    }
    result += replacement === null ? value.charAt(i) : replacement
    i += consumed
  }
  return result
}

function sourceTextGroups(doc) {
  const root = doc?.body ?? doc?.documentElement
  if (!root) return []
  const walker = doc.createTreeWalker(root, NodeFilter.SHOW_TEXT)
  const groups = []
  let node
  while ((node = walker.nextNode())) {
    const parent = node.parentElement
    if (!parent || parent.closest('script,style,head,title,#eread-decoration,#eread-overlays,[data-eread-generated]')) continue
    const block = parent.closest('p,h1,h2,h3,h4,h5,h6,li,blockquote,figcaption,dt,dd,div,section,article,body')
    const last = groups[groups.length - 1]
    if (!last || last.block !== block) groups.push({ block, nodes: [node], source: node.nodeValue })
    else last.nodes.push(node)
  }
  for (const group of groups) if (group.nodes.length > 1)
    group.source = group.nodes.map(textNode => textNode.nodeValue).join('')
  return groups
}

function prepareDocumentText(doc, nextDictionary) {
  let groups = sourceTextByDocument.get(doc)
  if (!groups) {
    groups = sourceTextGroups(doc)
    sourceTextByDocument.set(doc, groups)
  }
  return groups.map(group => {
    const converted = convertText(group.source, nextDictionary)
    if (converted.length !== group.source.length) throw new Error('简繁转换改变字符偏移')
    let offset = 0
    const values = []
    for (const textNode of group.nodes) {
      const length = textNode.nodeValue.length
      values.push(converted.slice(offset, offset + length))
      offset += length
    }
    return { nodes: group.nodes, values }
  })
}

function commitDocumentText(plans) {
  for (const { nodes, values } of plans) nodes.forEach((node, index) => { node.nodeValue = values[index] })
}

function loadedDocuments() {
  return view.renderer?.getLoadedDocuments?.() ?? (view.renderer?.getContents?.() ?? []).map(content => content.doc)
}

function applyDocumentConversion(doc, mode, nextDictionary) {
  if (!doc || appliedConversionByDocument.get(doc) === mode) return false
  if (nextDictionary || sourceTextByDocument.has(doc))
    commitDocumentText(prepareDocumentText(doc, nextDictionary))
  appliedConversionByDocument.set(doc, mode)
  return true
}

function prepareLoadedText(nextDictionary, nextMode) {
  return loadedDocuments().filter(doc => doc && appliedConversionByDocument.get(doc) !== nextMode)
    .map(doc => ({ doc, plans: prepareDocumentText(doc, nextDictionary) }))
}

function commitLoadedText(documents, mode) {
  for (const { doc, plans } of documents) {
    commitDocumentText(plans)
    appliedConversionByDocument.set(doc, mode)
  }
}

function installTransform() {
  const target = view.book?.transformTarget
  if (!target || transformedBooks.has(target)) return
  transformedBooks.add(target)
  target.addEventListener('data', event => {
    const detail = event.detail
    if (detail.type === 'text/css') {
      detail.data = Promise.resolve(detail.data).then(data => typeof data !== 'string' ? data : data
        .replace(/(?<=[{\s;])-epub-/gi, '')
        .replace(/(\d*\.?\d+)vw/gi, (_, value) => parseFloat(value) * window.innerWidth / 100 + 'px')
        .replace(/(\d*\.?\d+)vh/gi, (_, value) => parseFloat(value) * window.innerHeight / 100 + 'px'))
      return
    }
  })
}

// Style changes and flow candidates share the serialized operation owner. A failed/stale
// request restores its previous live rendition; raw book/Blob leases remain renderer-owned.
async function rollbackOperationStyle(operation) {
  const rollback = operation.rollbackStyle
  operation.rollbackStyle = null
  if (rollback && !closed) await rollback()
}
async function applyOperationStyle(style, operation) {
  const mode = style.conversion ?? 'ORIGINAL'
  const nextDictionary = await loadDictionary(mode)
  ensureCurrent(operation)
  const font = view.isFixedLayout ? null : selectFont(style)
  if (font) await font.face.load()
  ensureCurrent(operation)
  const changed = mode !== conversion
  const nextScroll = !!style.scroll
  const flowChanged = !view.isFixedLayout && view.renderer &&
    view.renderer.getAttribute('flow') !== (nextScroll ? 'scrolled' : 'paginated')
  const previous = { conversion, dictionary, styleCss, currentScroll, selectedFont }
  // A candidate loads from original resources under its target mode; do not mutate the
  // still-visible old document when one request changes flow and conversion together.
  const textPlans = changed && !flowChanged ? prepareLoadedText(nextDictionary, mode) : []
  operation.rollbackStyle = async () => {
    conversion = previous.conversion
    dictionary = previous.dictionary
    selectedFont = previous.selectedFont
    styleCss = previous.styleCss
    currentScroll = previous.currentScroll
    view.rollbackFlow(operation.flowTransition)
    operation.flowTransition = null
    if (changed) {
      const plans = prepareLoadedText(previous.dictionary, previous.conversion)
      commitLoadedText(plans, previous.conversion)
      if (previous.conversion === 'ORIGINAL')
        for (const { doc } of plans) sourceTextByDocument.delete(doc)
    }
    applyStyles()
    paintDecorations()
    try { await view.renderer?.prepareVisible?.() } catch (_) { /* report the original failure */ }
  }
  try {
    // During module loading the old owner still sees the old committed globals. beginFlow
    // creates a hidden, measurable candidate but does not release the previous surface.
    if (flowChanged) operation.flowTransition = await view.beginFlow(nextScroll ? 'scrolled' : 'paginated', {
      retiredLoad: ({ doc, index }) => {
        applyDocumentConversion(doc, previous.conversion, previous.dictionary)
        bindFont(doc, previous.selectedFont)
        applyReaderColors(doc, previous.styleCss.includes('--eread-reader-ink:'))
        applyReaderTracking(doc, previous.styleCss)
        attach(doc, index)
        paintDecorations([{ doc, index }])
      },
    })
    ensureCurrent(operation)
    if (changed) commitLoadedText(textPlans, mode)
    selectedFont = font
    conversion = mode
    dictionary = nextDictionary
    styleCss = `${style.css ?? ''}\n/* eread-conversion:${mode} */`
    currentScroll = nextScroll
    const renderer = view.renderer
    if (renderer) {
      renderer.inputEnabled = false
      if (!rendererHooks.has(renderer)) {
        rendererHooks.add(renderer)
        renderer.addEventListener('turn-timing', event => send('turnTiming', event.detail))
        renderer.addEventListener('surface-tap', event => {
          if (!working && !closed && renderer === view.renderer) send('tap', event.detail)
        })
        renderer.addEventListener('user-navigation', () => {
          if (!working && !closed && renderer === view.renderer) send('gesture', {})
        })
        renderer.addEventListener('error', event => {
          if (working || closed || renderer !== view.renderer) return
          renderer.inputEnabled = false
          view.style.pointerEvents = 'none'
          send('error', { message: String(event.detail?.message ?? event.detail ?? '翻页失败') })
        })
      }
      const flow = currentScroll ? 'scrolled' : 'paginated'
      if (renderer.getAttribute('flow') !== flow) renderer.setAttribute('flow', flow)
      const axis = style.pageAxis === 'vertical' ? 'vertical' : 'horizontal'
      if (renderer.getAttribute('swipe-axis') !== axis) renderer.setAttribute('swipe-axis', axis)
      renderer.setAttribute('page-effect', style.pageEffect ?? 'DIRECT')
      renderer.setAttribute('paper', style.paper ?? '#f6f1e5')
      // Fixed-layout ignores `paper`; its own zoom attribute decides whether the page fills the
      // width or the whole page stays visible.
      if (view.isFixedLayout) renderer.setAttribute('zoom',
        style.fixedLayoutFitWidth === false ? 'fit-page' : 'fit-width')
      if (style.animated && !currentScroll) renderer.setAttribute('animated', '')
      else renderer.removeAttribute('animated')
    }
    applyStyles()
    if (changed && !view.isFixedLayout) await view.renderer?.prepareVisible?.()
    ensureCurrent(operation)
    if (changed && mode === 'ORIGINAL')
      for (const { doc } of textPlans) sourceTextByDocument.delete(doc)
  } catch (error) {
    await rollbackOperationStyle(operation)
    throw error
  }
}

// ---- 样式 ----------------------------------------------------------------

function applyStyles() {
  const renderer = view.renderer
  if (!renderer) return
  for (const doc of renderer.getLoadedDocuments?.() ?? (renderer.getContents?.() ?? []).map(content => content.doc)) {
    bindFont(doc)
    applyReaderColors(doc, !view.isFixedLayout && styleCss.includes('--eread-reader-ink:'))
    if (!view.isFixedLayout) applyReaderTracking(doc, styleCss)
  }
  if (appliedStyles.get(renderer) === styleCss) return
  renderer.setStyles?.(['', styleCss])
  appliedStyles.set(renderer, styleCss)
}

// ---- 选区与点击 ----------------------------------------------------------

function clearFixedInputs() {
  for (const controller of fixedInputs.values()) controller.destroy()
  fixedInputs.clear()
}
function bindFixedInput(doc) {
  if (!view.isFixedLayout || fixedInputs.has(doc)) return
  const renderer = view.renderer
  const controller = new PagedTouchController({
    axis: () => 'horizontal', enabled: () => !closed && !working && renderer === view.renderer && renderer.inputEnabled !== false,
    busy: () => working, scale: () => window.visualViewport?.scale ?? 1,
    selected: () => doc.getSelection?.()?.isCollapsed === false,
    start: () => send('gesture', {}), move: () => {}, cancel: () => {},
    end: ({ distance }) => send('gesture', { forward: view.book?.dir === 'rtl' ? distance < 0 : distance > 0 }),
  })
  controller.bind(doc)
  fixedInputs.set(doc, controller)
}
function pruneFixedInputs() {
  const current = new Set((view.renderer?.getContents?.() ?? []).map(content => content.doc))
  for (const [doc, controller] of fixedInputs) if (!current.has(doc)) { controller.destroy(); fixedInputs.delete(doc) }
}

// Equal-length display conversion retains original node slices. Editing never writes display text.
function originalRangeText(doc, range) {
  const originals = new Map()
  for (const group of sourceTextByDocument.get(doc) ?? []) {
    let offset = 0
    for (const node of group.nodes) {
      originals.set(node, group.source.slice(offset, offset + node.nodeValue.length))
      offset += node.nodeValue.length
    }
  }
  const walker = doc.createTreeWalker(doc.body, NodeFilter.SHOW_TEXT)
  let result = '', node
  while ((node = walker.nextNode())) {
    if (node.parentElement?.closest('script,style,[data-eread-generated],#eread-overlays') || !range.intersectsNode(node)) continue
    const start = node === range.startContainer ? range.startOffset : 0
    const end = node === range.endContainer ? range.endOffset : node.nodeValue.length
    result += (originals.get(node) ?? node.nodeValue).slice(start, end)
  }
  return result
}

// 选区的宿主视口矩形。getBoundingClientRect 在 iframe 自己的视口里，先换算到宿主文档坐标，
// 宿主再按 WebView density 换成 Android 像素。只读一次布局，不碰文本内容，用于气泡即时定位。
function selectionAnchorRect(doc, range) {
  let rects = []
  try { rects = Array.from(range.getClientRects()) } catch (_) { rects = [] }
  if (!rects.length) {
    const box = range.getBoundingClientRect()
    if (box && (box.width || box.height)) rects = [box]
  }
  if (!rects.length) return null
  const viewWidth = doc.documentElement?.clientWidth || 1
  const viewHeight = doc.documentElement?.clientHeight || 1
  const visible = rects.filter(r => r.bottom > 0 && r.top < viewHeight && r.right > 0 && r.left < viewWidth)
  const lines = visible.length ? visible : rects
  // 气泡优先贴在选区上方（用第一行），上方放不下时翻到下方（用最后一行）。上下都报，
  // 让宿主的 readerAnnotationBubblePlacement 能自己选边，而不是被一个固定矩形锁死。
  const first = lines[0]
  const last = lines[lines.length - 1]
  const frame = doc.defaultView?.frameElement
  const toHost = (x, y) => {
    if (!frame) return { x, y }
    const bounds = frame.getBoundingClientRect()
    return { x: bounds.left + x * (frame.offsetWidth ? bounds.width / frame.offsetWidth : 1),
      y: bounds.top + y * (frame.offsetHeight ? bounds.height / frame.offsetHeight : 1) }
  }
  const top = toHost(first.left, first.top)
  const right = toHost(first.right, first.bottom)
  const bottom = toHost(last.left, last.bottom)
  return { left: top.x, top: top.y, right: right.x, bottom: bottom.y }
}

// Chromium 默认的选区色是灰蓝，压在纸色正文上很像"系统 bug"。这里统一换成低饱和的琥珀色，
// 与标记用的暖色系一致，同时保留足够的对比度让选中范围清楚可读。
function applySelectionTint(doc) {
  if (!doc || doc.getElementById('eread-selection-tint')) return
  try {
    const style = doc.createElement('style')
    style.id = 'eread-selection-tint'
    style.textContent = '::selection{background:rgba(240,186,90,.34);color:inherit}' +
      '::-webkit-selection{background:rgba(240,186,90,.34);color:inherit}'
    ;(doc.head || doc.documentElement)?.append(style)
  } catch (_) { /* 选区着色失败不影响阅读 */ }
}

// Older local MOBI renditions used these generated declarations for paragraph hints.
// Change only their prefix, keeping publisher declarations, DOM positions and anchors intact.
function repairLegacyMobiBlockLayout(doc) {
  for (const quote of doc.querySelectorAll('blockquote[style^="height:"]')) {
    const original = quote.getAttribute('style')
    const corrected = original.replace(
      /^height:([+-]?(?:\d+(?:\.\d+)?|\.\d+)(?:px|pt|em|rem|ex|cm|mm|in|pc|%)?);width:([+-]?(?:\d+(?:\.\d+)?|\.\d+)(?:px|pt|em|rem|ex|cm|mm|in|pc|%)?);/i,
      'margin-top:$1;text-indent:$2;')
    if (corrected !== original) quote.setAttribute('style', corrected)
  }
}

function attach(doc, index) {
  if (!doc || attached.has(doc)) return
  attached.add(doc)
  if (legacyMobiBlockLayout) repairLegacyMobiBlockLayout(doc)
  bindFixedInput(doc)
  applySelectionTint(doc)

  doc.addEventListener('click', event => {
    if (working || closed || view.renderer?.inputEnabled === false) {
      event.preventDefault()
      event.stopImmediatePropagation()
      return
    }
    const selection = doc.getSelection?.()
    if (selection && !selection.isCollapsed) return
    const target = event.target instanceof Element ? event.target : null
    // Links/media controls own their tap. Sending an edge tap too would race their own
    // navigation with an unrelated next/previous request.
    if (target?.closest('a,button,input,textarea,select,summary,video,audio,[contenteditable="true"]')) return
    const image = target?.closest('img, svg image')
    if (image && !image.closest('a')) {
      event.preventDefault()
      const raw = image.currentSrc || image.getAttribute('src') || image.getAttribute('xlink:href') || ''
      let src = raw
      try { src = new URL(raw, doc.baseURI).href } catch (_) { /* 保留原值 */ }
      send('image', { src, alt: image.getAttribute('alt') || '' })
      return
    }
    // 分页器负责滑动翻页；普通点击只交给宿主开关工具栏。
    send('tap', {
      x: view.book?.dir === 'rtl' ? 1 - event.clientX / Math.max(1, doc.documentElement.clientWidth)
        : event.clientX / Math.max(1, doc.documentElement.clientWidth),
      y: event.clientY / Math.max(1, doc.documentElement.clientHeight),
    })
  }, true)

  doc.addEventListener('touchstart', () => { manualContact = true; lastManualMotion = performance.now() }, { passive: true })
  for (const name of ['touchend', 'touchcancel']) doc.addEventListener(name, () => { manualContact = false; lastManualMotion = performance.now() }, { passive: true })
  doc.addEventListener('scroll', () => { lastManualMotion = performance.now() }, { passive: true, capture: true })
  // 选区一变化就回传矩形，气泡据此立刻出现；CFI/上下文/原文这些重活交给静默去抖。
  // 两者分开的原因：气泡的等待时间不该等于「遍历整篇文档文本节点」的耗时。
  // 两个定时器是同文档的：拖手柄跨页时前一个文档的 pending 任务必须先取消，否则会把旧
  // 选区当成新选区再回传一次。
  let liveFrame = 0
  let detailTimer = 0
  const cancelPending = () => {
    if (liveFrame) { cancelAnimationFrame(liveFrame); liveFrame = 0 }
    if (detailTimer) { clearTimeout(detailTimer); detailTimer = 0 }
  }
  selectionCancellers.set(doc, cancelPending)
  doc.addEventListener('selectionchange', () => {
    const selection = doc.getSelection?.()
    if (!selection || selection.isCollapsed || !selection.rangeCount) {
      // Do NOT cancel the detail timer here. Tapping a platform toolbar item collapses the DOM
      // selection *before* the action is dispatched, so cancelling would kill the very pass that
      // produces the anchor the action needs. The pending pass re-reads the selection and no-ops
      // if it really is gone.
      if (liveFrame) { cancelAnimationFrame(liveFrame); liveFrame = 0 }
      if (lastSelectionDocument !== doc) return
      lastSelectionDocument = null
      send('selectionLive', { index, text: '', rect: null })
      return
    }
    // 同一时刻只有一个文档拥有选区；别的文档（比如翻到新页后残留的旧监听）要静默让位。
    if (lastSelectionDocument && lastSelectionDocument !== doc) {
      selectionCancellers.get(lastSelectionDocument)?.()
    }
    lastSelectionDocument = doc
    const text = selection.toString().trim()
    if (!text) { send('selectionLive', { index, text: '', rect: null }); return }
    const range = selection.getRangeAt(0)
    cancelPending()
    liveFrame = requestAnimationFrame(() => {
      liveFrame = 0
      send('selectionLive', { index, text, rect: selectionAnchorRect(doc, range) })
    })
    detailTimer = setTimeout(() => {
      detailTimer = 0
      // Prefer the live selection, but fall back to the range captured when the detail pass was
      // scheduled: a toolbar tap collapses the DOM selection first and we still owe it an anchor.
      const current = doc.getSelection?.()
      const usable = current && !current.isCollapsed && current.rangeCount
      const live = usable ? current.getRangeAt(0) : range
      const liveText = usable ? current.toString().trim() : text
      if (!liveText) return
      let cfi = ''
      try { cfi = view.getCFI(index, live) } catch (_) { /* CFI 计算失败则只回传文本 */ }
      // 批注要能在换引擎后仍然定位：把选区前后的原文一起带回去，重开书时按上下文重新找位置。
      let before = ''
      let after = ''
      try {
        const pre = doc.createRange()
        pre.selectNodeContents(doc.body)
        pre.setEnd(live.startContainer, live.startOffset)
        before = pre.toString().slice(-40)
        const post = doc.createRange()
        post.selectNodeContents(doc.body)
        post.setStart(live.endContainer, live.endOffset)
        after = post.toString().slice(0, 40)
      } catch (_) { /* 跨节点选区偶发，缺上下文不影响本次标注 */ }
      send('selection', { text: liveText, cfi, index, before, after, sourceText: originalRangeText(doc, live) })
    }, SELECTION_DETAIL_DELAY_MS)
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

// Search quotes come from archive extraction, whose BR/whitespace representation can differ
// from the live DOM. Resolve in the original text stream, then map back to the same live nodes;
// equal-length Chinese display conversion must never change the selected source occurrence.
function searchRange(doc, quote, exactOnly = false) {
  if (!quote?.highlight || !doc.body) return null
  const originals = new Map()
  for (const group of sourceTextByDocument.get(doc) ?? []) {
    let offset = 0
    for (const node of group.nodes) {
      originals.set(node, group.source.slice(offset, offset + node.nodeValue.length))
      offset += node.nodeValue.length
    }
  }
  const nodes = textIndex(doc).nodes.filter(item => !item.node.parentElement?.closest('head,title,#eread-decoration,#eread-overlays,[data-eread-generated]'))
  let source = ''
  for (const item of nodes) {
    item.start = source.length
    source += originals.get(item.node) ?? item.node.nodeValue
    item.end = source.length
  }
  const whitespace = /[\u0009-\u000d\u001c-\u0020\u00a0\u1680\u2000-\u200a\u2028\u2029\u202f\u205f\u3000]/u
  const compact = value => Array.from(value).filter(char => !whitespace.test(char)).join('')
  const starts = [], ends = []
  let text = ''
  for (let i = 0; i < source.length;) {
    const char = String.fromCodePoint(source.codePointAt(i))
    if (!whitespace.test(char)) {
      text += char
      for (let j = 0; j < char.length; j++) { starts.push(i); ends.push(i + char.length) }
    }
    i += char.length
  }
  const needle = compact(quote.highlight)
  if (!needle) return null
  const before = compact(quote.before ?? ''), after = compact(quote.after ?? '')
  let best = -1, score = -1, ambiguous = false
  if (!exactOnly) for (let index = text.indexOf(needle); index >= 0; index = text.indexOf(needle, index + 1)) {
    let matched = 0
    for (let i = 1; i <= before.length && index >= i; i++) {
      if (before[before.length - i] !== text[index - i]) break
      matched++
    }
    for (let i = 0; i < after.length && index + needle.length + i < text.length; i++) {
      if (after[i] !== text[index + needle.length + i]) break
      matched++
    }
    if (matched > score) { best = index; score = matched; ambiguous = false }
    else if (matched === score) ambiguous = true
  }
  // Fresh search locators carry the offset in the compact ORIGINAL text stream. Prefer it
  // only when its quote still matches; this handles repeated, byte-identical paragraphs too.
  let hash = 0, hash2 = 0x811c9dc5 | 0
  for (let i = 0; i < text.length; i++) {
    hash = (Math.imul(hash, 31) + text.charCodeAt(i)) | 0
    hash2 = Math.imul(hash2 ^ text.charCodeAt(i), 0x01000193)
  }
  const sameSource = text.length === quote.compactLength && hash === quote.compactHash && hash2 === quote.compactHash2
  const exact = quote.compactStart
  if (sameSource && Number.isInteger(exact) && exact >= 0 && text.startsWith(needle, exact)) {
    best = exact
    ambiguous = false
  }
  // Older quote-only anchors require unique context; never guess the first duplicate.
  if (best < 0 || ambiguous) return null
  const start = starts[best], end = ends[best + needle.length - 1]
  const first = nodes.find(item => start >= item.start && start < item.end)
  const last = nodes.find(item => end > item.start && end <= item.end)
  if (!first || !last) return null
  const range = doc.createRange()
  range.setStart(first.node, start - first.start)
  range.setEnd(last.node, end - last.start)
  return range
}

function cssColor(argb) {
  const value = argb >>> 0
  return `rgba(${(value >>> 16) & 255},${(value >>> 8) & 255},${value & 255},${((value >>> 24) & 255) / 255})`
}

function paintDecorations(contents = view.renderer?.getContents?.() ?? []) {
  for (const { doc, index } of contents) {
    const highlights = doc.defaultView?.CSS?.highlights
    if (!highlights || !doc.body) continue
    const previous = paintedDocuments.get(doc) ?? new Set()
    for (const name of previous) highlights.delete(name)
    const painted = new Set()
    let css = ''
    for (const decoration of decorations) {
      if (decoration.index >= 0 && decoration.index !== index) continue
      let range = null
      if (decoration.cfi) try {
        const resolved = view.resolveCFI(decoration.cfi)
        if (resolved.index === index) range = resolved.anchor(doc)
      } catch (_) { /* old records retain the quote/context fallback */ }
      range ??= decoration.id === 'reader-search-hit' ? searchRange(doc, decoration) : findRange(doc, decoration)
      if (!range) continue
      const name = 'eread-' + String(decoration.id).replace(/[^a-zA-Z0-9_-]/g, '')
      const color = cssColor(decoration.color ?? 0x33FFC800)
      highlights.set(name, new doc.defaultView.Highlight(range)); painted.add(name)
      // 划线样式是记录自身的属性：直线与波浪同色，只是 text-decoration-style 不同。
      // 背景色仅在「标记」时保留；纯划线不加底纹，否则两者在视觉上无法区分。
      const decoration_ = decoration.underline
        ? 'text-decoration:underline;text-decoration-color:' + color + ';' +
          'text-decoration-style:' + (decoration.wave ? 'wavy' : 'solid') + ';'
        : ''
      css += '::highlight(' + name + '){' +
        (decoration.underline ? decoration_ : 'background-color:' + color + ';') + '}'
    }
    paintedDocuments.set(doc, painted)
    let style = doc.getElementById('eread-decoration')
    if (!style) { style = doc.createElement('style'); style.id = 'eread-decoration'; doc.head.append(style) }
    style.textContent = css
  }
}

// ---- 事件 ---------------------------------------------------------------

view.addEventListener('load', event => {
  openTiming('document-loaded')
  const doc = event.detail?.doc
  if (doc) {
    // The renderer emits load from its synchronous afterLoad hook, before first layout. Save source
    // groups only while conversion needs them; untouched ORIGINAL documents need no extra residency.
    applyDocumentConversion(doc, conversion, dictionary)
    bindFont(doc)
    applyReaderColors(doc, !view.isFixedLayout && styleCss.includes('--eread-reader-ink:'))
    if (!view.isFixedLayout) applyReaderTracking(doc, styleCss)
  }
  applyStyles()
  attach(event.detail?.doc, event.detail?.index)
  for (const content of view.renderer?.getContents?.() ?? []) attach(content.doc, content.index)
  paintDecorations()
})

let currentScroll = false

/** Raw bytes are only the IO tier. Each renderer owns its separate bounded, font-ready layout window. */
function prefetchAround(index) {
  const next = view.book?.sections?.slice(index + 1).find(section => section.linear !== 'no')
  archiveLoader?.prefetch(next?.id)
}

function locationPayload() {
  const detail = view.lastLocation
  if (!detail) throw new Error('排版没有返回有效位置')
  const index = detail.section?.current ?? 0
  return {
    fraction: detail.fractionStart ?? detail.fraction ?? 0,
    sectionFraction: detail.section?.fraction ?? 0,
    cfi: detail.cfi ?? '', index,
    href: view.book?.sections?.[index]?.id ?? '',
    title: detail.tocItem?.label ?? '',
  }
}
view.addEventListener('relocate', () => {
  if (!pendingOperation) lastManualMotion = performance.now()
  if (working || pendingOperation || closed || parked) return
  const payload = locationPayload()
  prefetchAround(payload.index)
  send('relocate', { ...payload, requestId: committedId })
})

view.addEventListener('error', event => {
  send('error', { message: String(event.detail?.message ?? event.detail ?? '') })
})

// ---- Serialized operations ------------------------------------------------
let closed = false
let parked = false
let working = false
let pendingOperation = null
let latestId = 0
let committedId = 0
let openingClock = null
function openTiming(stage) {
  if (openingClock !== null && !closed) send('openTiming', { stage, elapsedMs: performance.now() - openingClock })
}
const frame = () => new Promise(resolve => requestAnimationFrame(resolve))
function ensureCurrent(operation) {
  if (closed || operation.id !== latestId) throw new DOMException('操作已过期', 'AbortError')
}
async function displayResolved(resolved) {
  if (!resolved || !Number.isInteger(resolved.index) || !view.book.sections[resolved.index])
    throw new Error('无法解释阅读位置，旧记录已保留')
  await view.renderer.goTo(resolved)
  if (!view.lastLocation || view.lastLocation.section?.current !== resolved.index) throw new Error('目标章节加载失败')
}
async function navigateTo(target) {
  if (target?.editViewport && view.renderer?.matchesEditViewport?.(target.editViewport)) {
    const index = view.book.sections.findIndex(section => section.id === target.href?.split('#')[0])
    await displayResolved({ index, anchor: target.fraction ?? 0, editViewport: target.editViewport })
    return
  }
  if (target?.cfi) {
    try { await displayResolved(view.resolveCFI(target.cfi)); return } catch (_) { /* explicit fallback below */ }
  }
  if (target?.text?.highlight) {
    const href = (target.href ?? '').split('#')[0]
    let index = view.book.sections.findIndex(section => section.id === href)
    if (index < 0 && Number.isInteger(target.index)) index = target.index
    await displayResolved({ index, anchor: doc => {
      const range = searchRange(doc, target.text)
      if (!range) throw new Error('无法唯一定位搜索片段，请重新搜索')
      return range
    } })
    return
  }
  if (typeof target?.totalFraction === 'number') {
    await displayResolved(view.resolveNavigation({ fraction: target.totalFraction })); return
  }
  if (!target) {
    const href = view.book.landmarks?.find(item => item.type.includes('bodymatter') || item.type.includes('text'))?.href
    await displayResolved(href ? view.book.resolveHref(href) : { index: view.book.sections.findIndex(section => section.linear !== 'no') })
    return
  }
  const href = target.href || ''
  if (href.includes('#') || typeof target.fraction !== 'number') {
    await displayResolved(view.book.resolveHref(href)); return
  }
  let index = view.book.sections.findIndex(section => section.id === href)
  if (index < 0 && Number.isInteger(target.index)) index = target.index
  await displayResolved({ index, anchor: Math.max(0, Math.min(1, target.fraction)) })
}
async function settle(operation, cfi) {
  await view.renderer?.prepareVisible?.()
  ensureCurrent(operation)
  if (view.renderer?.readyForPresentation) {
    if (operation.kind === 'style' && cfi) await displayResolved(view.resolveCFI(cfi))
    return
  }
  const all = view.renderer?.getContents?.() ?? []
  const contents = all.filter(content => content.visible !== false)
  for (const { doc } of contents) {
    if (!doc) continue
    if (operation.style.font && !view.isFixedLayout) {
      const sample = (doc.body?.textContent ?? '').slice(0, 512) || '阅读'
      const faces = await doc.fonts.load(`${operation.style.bold ? 700 : 400} ${operation.style.fontSize}px "ERead"`, sample)
      if (!faces.length || faces.some(face => face.status !== 'loaded')) throw new Error('目标字体加载失败')
    }
    await doc.fonts?.ready
    ensureCurrent(operation)
  }
  await frame()
  ensureCurrent(operation)
  if (cfi && !view.isFixedLayout) await displayResolved(view.resolveCFI(cfi))
  await frame()
  await frame()
  ensureCurrent(operation)
}
async function perform(operation) {
  // Chromium can reset an iframe's outer scroller to its leading blank column on reattachment.
  // Only restore the exact saved CFI after the real attached viewport has reached layout.
  if (operation.kind === 'resume') { await frame(); await frame(); ensureCurrent(operation) }
  if (view.renderer) {
    view.renderer.inputEnabled = false
    await view.renderer.whenIdle?.()
    ensureCurrent(operation)
    view.renderer.flushLocation?.()
  }
  if (operation.kind === 'open') {
    openingClock = performance.now()
    legacyMobiBlockLayout = operation.style.legacyMobiBlockLayout === true
    selectFont(operation.style)
    // Dictionary bytes are independent of the archive. Start both immediately, but commit the
    // dictionary only after the operation's generation check; chapter transforms read that commit.
    const dictionaryRequest = loadDictionary(operation.style.conversion ?? 'ORIGINAL')
    dictionaryRequest.catch(() => {})
    const loader = await makeNativeBook(operation.base)
    openTiming('archive')
    if (closed) { loader.dispose(); ensureCurrent(operation) }
    archiveLoader = loader
    const nextDictionary = await dictionaryRequest
    openTiming('dictionary')
    ensureCurrent(operation)
    conversion = operation.style.conversion ?? 'ORIGINAL'
    dictionary = nextDictionary
    await view.open(loader.book, { flow: operation.style.scroll ? 'scrolled' : 'paginated' })
    openTiming('renderer')
    ensureCurrent(operation)
    installTransform()
  }
  const anchor = operation.target ?? (view.lastLocation?.cfi ? { cfi: view.lastLocation.cfi } : null)
  const previousMode = conversion
  await applyOperationStyle(operation.style, operation)
  if (operation.kind === 'open') openTiming('style')
  ensureCurrent(operation)
  if (operation.kind === 'next') await view.next()
  else if (operation.kind === 'previous') await view.prev()
  else if (operation.kind === 'open' || operation.kind === 'navigate' || operation.flowTransition || operation.target || previousMode !== conversion || !view.lastLocation)
    await navigateTo(anchor)
  if (operation.kind === 'open') openTiming('navigation')
  await settle(operation, operation.kind === 'style' ? anchor?.cfi : view.lastLocation?.cfi)
  if (operation.kind === 'open') { openTiming('ready'); openingClock = null }
  const location = locationPayload()
  ensureCurrent(operation)
  view.commitFlow(operation.flowTransition)
  operation.flowTransition = null
  operation.rollbackStyle = null
  pruneFixedInputs()
  committedId = operation.id
  send('complete', { id: operation.id, status: 'ready', location })
  prefetchAround(location.index)
}
async function drain() {
  if (working) return
  working = true
  view.style.pointerEvents = 'none'
  if (view.renderer) view.renderer.inputEnabled = false
  for (const controller of fixedInputs.values()) controller.cancel()
  try {
    while (pendingOperation && !closed) {
      const operation = pendingOperation
      pendingOperation = null
      try { await perform(operation) }
      catch (error) {
        try { await rollbackOperationStyle(operation) } catch (_) { /* preserve the original operation error */ }
        if (operation.kind === 'open') openingClock = null
        if (closed) { try { view.close() } finally { archiveLoader?.dispose(); archiveLoader = null } }
        send('complete', { id: operation.id, status: closed || operation.id !== latestId ? 'cancelled' : 'failed', message: String(error?.message ?? error) })
      }
    }
  } finally {
    working = false
    const enabled = !closed && !parked && committedId === latestId
    if (view.renderer) view.renderer.inputEnabled = enabled
    view.style.pointerEvents = enabled ? '' : 'none'
  }
}

// ---- Host API -------------------------------------------------------------
// The old rendition owns this short-lived visual change. Never reload a resource or replace its
// markup for a keystroke. The Android owner closes this session after the real revision is ready.
let liveTextPreview = null
function writePreviewGroup(group, lengths, text) {
  let offset = 0
  group.nodes.forEach((node, index) => {
    node.nodeValue = text.slice(offset, offset + lengths[index])
    offset += lengths[index]
  })
}

// Mirror the archive writer's paragraph merge. Preflight the full sibling span before
// changing the live DOM, so a protected node never flashes or gets lost in a preview.
function previewParagraphMerge(doc, renderer, range, groups, replacement) {
  const first = range.startContainer, last = range.endContainer
  const left = first.parentElement, right = last.parentElement
  if (!left || !right || left === right || left.parentNode !== right.parentNode) return false
  const attrs = [...left.attributes]
  const compatible = node => node?.localName === 'p' && node.childNodes.length === 1 &&
    node.firstChild.nodeType === Node.TEXT_NODE && !node.hasAttribute('id') && !node.hasAttribute('name') &&
    node.attributes.length === attrs.length && attrs.every(attr => node.getAttribute(attr.name) === attr.value)
  if (!compatible(left)) return false
  const removed = []
  for (let node = left.nextSibling; node; node = node.nextSibling) {
    if (!compatible(node) && (node.nodeType !== Node.TEXT_NODE || node.nodeValue.trim())) return false
    removed.push(node)
    if (node === right) break
  }
  if (removed.at(-1) !== right) return false
  const firstGroup = groups.find(group => group.nodes.length === 1 && group.nodes[0] === first)
  const lastGroup = groups.find(group => group.nodes.length === 1 && group.nodes[0] === last)
  if (!firstGroup || !lastGroup) return false
  const remaining = []
  const removedNodes = new Set(removed.flatMap(node => node.nodeType === Node.TEXT_NODE ? [node] : [node.firstChild]))
  for (const group of groups) {
    const count = group.nodes.filter(node => removedNodes.has(node)).length
    if (count === 0) remaining.push(group)
    else if (count !== group.nodes.length) return false
  }
  const source = firstGroup.source
  const merged = source.slice(0, range.startOffset) + replacement + lastGroup.source.slice(range.endOffset)
  const display = convertText(merged)
  if (display.length !== merged.length) return false
  const parent = left.parentNode
  const after = right.nextSibling
  liveTextPreview = () => {
    for (const node of removed) parent.insertBefore(node, after)
    firstGroup.source = source
    first.nodeValue = convertText(source)
    sourceTextByDocument.set(doc, groups)
    commitDocumentText(prepareDocumentText(doc, dictionary))
    renderer.flushLocation?.()
  }
  firstGroup.source = merged
  first.nodeValue = display
  removed.forEach(node => node.remove())
  sourceTextByDocument.set(doc, remaining)
  renderer.flushLocation?.()
  return true
}

window.eread = {
  isIdle() {
    return !closed && !parked && !pendingOperation && !manualContact && performance.now() - lastManualMotion > 1200 && view.renderer?.canRetain === true
  },
  captureEditPosition() {
    const viewport = view.renderer?.captureEditViewport?.()
    if (!viewport || !view.lastLocation) return null
    const location = locationPayload()
    return { ...location, index: viewport.index, href: view.book.sections[viewport.index].id,
      sectionFraction: viewport.fraction, cfi: viewport.index === location.index ? location.cfi : '',
      editViewport: viewport }
  },
  sourceAnchor(locator) {
    if (!locator.cfi) return null
    const resolved = view.resolveCFI(locator.cfi)
    const contents = view.renderer.getContents?.() ?? []
    const doc = contents.find(item => item.index === resolved.index)?.doc
    if (!doc || typeof resolved.anchor !== 'function') return null
    const range = resolved.anchor(doc)
    const pre = doc.createRange()
    pre.selectNodeContents(doc.body)
    pre.setEnd(range.startContainer, range.startOffset)
    const full = doc.createRange(); full.selectNodeContents(doc.body)
    // CFI bounds refer to DOM text. Count in the whitespace-independent source stream
    // so browser CRLF normalization and BR elements cannot change the selected endpoints.
    const compact = value => value.replace(/[\u0009-\u000d\u001c-\u0020\u00a0\u1680\u2000-\u200a\u2028\u2029\u202f\u205f\u3000]/gu, '')
    const source = compact(originalRangeText(doc, full))
    const start = compact(originalRangeText(doc, pre)).length
    let end
    if (locator.text?.sourceHighlight) {
      pre.setEnd(range.endContainer, range.endOffset)
      end = compact(originalRangeText(doc, pre)).length
    }
    let hash = 0, hash2 = 0x811c9dc5 | 0
    for (let i = 0; i < source.length; i++) {
      hash = (Math.imul(hash, 31) + source.charCodeAt(i)) | 0
      hash2 = Math.imul(hash2 ^ source.charCodeAt(i), 0x01000193)
    }
    return { start, end, length: source.length, hash, hash2 }
  },
  execute(json) {
    const operation = JSON.parse(json)
    if (closed || (parked && operation.kind !== 'resume') || operation.id <= latestId) {
      send('complete', { id: operation.id, status: 'cancelled' }); return
    }
    latestId = operation.id
    if (operation.kind === 'resume') parked = false
    view.renderer?.interrupt?.()
    if (pendingOperation) send('complete', { id: pendingOperation.id, status: 'cancelled' })
    pendingOperation = operation
    void drain()
  },
  park(expected) {
    const renderer = view.renderer
    // Native READY alone cannot see a JS-owned gesture. Reuse only a quiescent live page, and
    // require the exact saved CFI after flushing rather than silently returning at a newer place.
    if (closed || working || pendingOperation || renderer?.canRetain !== true || !expected?.cfi) return false
    renderer.inputEnabled = false
    renderer.flushLocation?.()
    const location = locationPayload()
    if (location.cfi !== expected.cfi || location.index !== expected.index) return false
    parked = true
    view.style.pointerEvents = 'none'
    for (const { doc } of renderer.getContents?.() ?? []) doc.getSelection?.()?.removeAllRanges()
    return true
  },
  validateRetained(expected) {
    if (closed || !parked || working || committedId !== latestId || view.renderer?.canRetain !== true) return false
    // Compositor inertia/resize may settle after detachment. Never call an old saved anchor
    // ready if the actual live document drifted while native position events were fenced out.
    view.renderer.flushLocation?.()
    const location = locationPayload()
    if (view.renderer.canRetain !== true || !expected?.cfi || location.cfi !== expected.cfi || location.index !== expected.index) return false
    return true
  },
  close() {
    if (closed) return
    closed = true
    selectedFont = null
    requestedFont = null
    clearFixedInputs()
    if (pendingOperation) send('complete', { id: pendingOperation.id, status: 'cancelled' })
    pendingOperation = null
    try { view.close() } finally { archiveLoader?.dispose(); archiveLoader = null }
  },

  decorate(json) {
    decorations = JSON.parse(json) ?? []
    paintDecorations()
  },

  selection() {
    const contents = view.renderer?.getContents?.() ?? []
    if (!contents.length) { send('selection', { text: '', cfi: '' }); return }
    const content = contents.find(content => content.doc.getSelection?.()?.isCollapsed === false) ?? contents[0]
    const doc = content.doc
    const selection = doc.getSelection?.()
    const text = selection && !selection.isCollapsed ? selection.toString().trim() : ''
    let cfi = ''
    try { cfi = text ? view.getCFI(content.index, selection.getRangeAt(0)) : '' } catch (_) { /* 同上 */ }
    send('selection', { text, cfi, index: content.index })
  },

  clearSelection() {
    for (const content of view.renderer?.getContents?.() ?? []) content.doc.getSelection?.()?.removeAllRanges()
  },

  previewTextEdit(edit) {
    if (liveTextPreview || closed || parked || working || manualContact || pendingOperation || latestId !== committedId ||
        !edit?.highlight || /[\r\n]/.test(edit.replacement)) return false
    const renderer = view.renderer
    const content = renderer?.getContents?.().find(item =>
        view.book?.sections?.[item.index]?.id === edit.href &&
        (renderer.isSectionInViewport?.(item.index) ?? item.visible))
    const doc = content?.doc
    if (!doc) return false
    const range = searchRange(doc, edit, true)
    if (!range || range.startContainer.nodeType !== Node.TEXT_NODE || range.endContainer.nodeType !== Node.TEXT_NODE) return false
    const node = range.startContainer
    const groups = sourceTextByDocument.get(doc) ?? sourceTextGroups(doc)
    if (node !== range.endContainer)
      return edit.mergeParagraphs === true && previewParagraphMerge(doc, renderer, range, groups, edit.replacement)
    const group = groups.find(item => item.nodes.includes(node))
    if (!group) return false
    const lengths = group.nodes.map(item => item.nodeValue.length)
    const index = group.nodes.indexOf(node)
    const prefix = lengths.slice(0, index).reduce((sum, length) => sum + length, 0)
    const from = prefix + range.startOffset, to = prefix + range.endOffset
    const selected = group.source.slice(from, to)
    if (selected !== edit.highlight &&
        (!edit.mergeParagraphs || selected.replace(/\r\n?/g, '\n') !== edit.highlight.replace(/\r\n?/g, '\n'))) return false
    const source = group.source
    const nextSource = source.slice(0, from) + edit.replacement + source.slice(to)
    const nextLengths = lengths.slice()
    nextLengths[index] += edit.replacement.length - (to - from)
    const display = convertText(nextSource)
    if (display.length !== nextSource.length) return false
    liveTextPreview = () => {
      group.source = source
      writePreviewGroup(group, lengths, convertText(source))
    }
    sourceTextByDocument.set(doc, groups)
    group.source = nextSource
    writePreviewGroup(group, nextLengths, display)
    return true
  },

  rollbackTextPreview() {
    if (!liveTextPreview) return
    const rollback = liveTextPreview
    liveTextPreview = null
    rollback()
  },
}

send('hostReady')
window.addEventListener('pagehide', () => window.eread.close(), { once: true })
