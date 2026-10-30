import { applyReaderProseLayout } from './reader-prose.js'
import { capturePublicationBackground, publicationBackground } from './publication-background.js'

export const nextFrame = () => document.hidden ? Promise.resolve() : new Promise(resolve => requestAnimationFrame(resolve))
export const abortError = () => new DOMException('排版任务已失效', 'AbortError')
export const adjacentIndex = (sections, index, direction) => {
    for (let i = index + direction; i >= 0 && i < sections.length; i += direction)
        if (sections[i]?.linear !== 'no') return i
    return null
}
export async function settleFonts(doc) {
    const body = doc.body ?? doc.documentElement
    const computed = doc.defaultView.getComputedStyle(body)
    if (computed.fontFamily.includes('ERead')) {
        const faces = await doc.fonts.load(`${computed.fontWeight} ${computed.fontSize} ${computed.fontFamily}`,
            body.textContent.slice(0, 512) || '阅读')
        if (!faces.length || faces.some(face => face.status !== 'loaded')) throw new Error('目标字体加载失败')
    }
    await doc.fonts.ready
    await nextFrame()
}
export const idleTask = action => {
    let cancelled = false
    const run = () => { if (!cancelled) action() }
    const id = globalThis.requestIdleCallback ? requestIdleCallback(run, { timeout: 180 }) : setTimeout(run, 0)
    return () => { cancelled = true; if (globalThis.cancelIdleCallback) cancelIdleCallback(id); else clearTimeout(id) }
}

// Each live document has exactly one section lease. The URL guard on unload protects a new
// transform generation when an old load finishes after its owner was disposed.
export class ScrollFrame {
    element = document.createElement('div')
    iframe = document.createElement('iframe')
    doc = null
    extent = 1
    vertical = false
    reverse = false
    disposed = false
    ready
    #section
    #src
    #styles
    #width
    #height
    #onLoad
    #onResize
    #observer
    #rejectLoad
    constructor({ section, width, height, styles, onLoad, onResize }) {
        this.#section = section; this.#width = width; this.#height = height
        this.#styles = styles; this.#onLoad = onLoad; this.#onResize = onResize
        Object.assign(this.element.style, { position: 'relative', visibility: 'hidden', flex: '0 0 auto',
            width: width + 'px', minWidth: '0', minHeight: '0', maxWidth: '0', maxHeight: '0', overflow: 'hidden' })
        this.iframe.setAttribute('sandbox', 'allow-same-origin allow-scripts')
        this.iframe.setAttribute('scrolling', 'no')
        Object.assign(this.iframe.style, { display: 'block', border: '0', width: width + 'px', height: height + 'px' })
        this.element.append(this.iframe)
        this.#observer = new ResizeObserver(() => this.measure())
    }
    start() {
        this.ready = this.#load()
        return this.ready
    }
    async #load() {
        const src = await this.#section.load()
        this.#src = src
        if (this.disposed) { this.#release(); throw abortError() }
        await new Promise((resolve, reject) => {
            let timer
            const finish = error => {
                clearTimeout(timer); this.iframe.removeEventListener('load', loaded); this.#rejectLoad = null
                error ? reject(error) : resolve()
            }
            const loaded = () => {
                if (this.disposed) { finish(abortError()); return }
                const doc = this.iframe.contentDocument
                if (!doc || doc.URL !== src) return
                this.doc = doc
                try {
                    this.element.style.background = capturePublicationBackground(doc) ?? ''
                    this.#applyStyles()
                    this.#onLoad(doc)
                    const style = doc.defaultView.getComputedStyle(doc.body ?? doc.documentElement)
                    this.vertical = style.writingMode.startsWith('vertical')
                    this.reverse = style.writingMode === 'vertical-rl'
                    this.#frameLayout()
                    finish()
                } catch (error) { finish(error) }
            }
            this.#rejectLoad = error => finish(error)
            this.iframe.addEventListener('load', loaded)
            timer = setTimeout(() => finish(new Error('章节加载超时')), 20_000)
            this.iframe.src = src
        })
        await settleFonts(this.doc)
        if (this.disposed) throw abortError()
        this.measure()
        this.#observer.observe(this.doc.body ?? this.doc.documentElement)
        return this
    }
    #applyStyles() {
        const values = Array.isArray(this.#styles) ? this.#styles : ['', this.#styles ?? '']
        for (const [i, text] of values.entries()) {
            let style = this.doc.getElementById('eread-surface-style-' + i)
            if (!style) {
                style = this.doc.createElement('style'); style.id = 'eread-surface-style-' + i
                i === 0 ? this.doc.head.prepend(style) : this.doc.head.append(style)
            }
            style.textContent = text
        }
    }
    #frameLayout() {
        const root = this.doc.documentElement, body = this.doc.body ?? root
        const style = this.doc.defaultView.getComputedStyle(root)
        applyReaderProseLayout(this.doc, style)
        const margin = side => {
            const value = Number.parseFloat(style.getPropertyValue(`--eread-margin-${side}`))
            return Number.isFinite(value) ? Math.max(0, Math.min(64, value)) : 0
        }
        const left = margin('left'), right = margin('right')
        const top = margin('top'), bottom = margin('bottom')
        if (this.vertical) {
            root.style.setProperty('height', this.#height + 'px', 'important')
            root.style.setProperty('padding', `${top}px ${right}px ${bottom}px ${left}px`, 'important')
            body.style.setProperty('max-height', Math.max(1, this.#height - top - bottom) + 'px', 'important')
            body.style.setProperty('max-width', 'none', 'important')
        } else {
            root.style.setProperty('width', this.#width + 'px', 'important')
            root.style.setProperty('padding', `${top}px ${right}px ${bottom}px ${left}px`, 'important')
            body.style.setProperty('max-width', Math.max(1, Math.min(720, this.#width - left - right)) + 'px', 'important')
            body.style.setProperty('max-height', 'none', 'important')
        }
        root.style.setProperty('box-sizing', 'border-box', 'important')
        root.style.setProperty('column-width', 'auto', 'important')
        root.style.setProperty('overflow', 'hidden', 'important')
        body.style.setProperty('margin', '0 auto', 'important')
        for (const image of body.querySelectorAll('img,svg,video')) {
            image.style.setProperty('max-width', '100%', 'important')
            image.style.setProperty('object-fit', 'contain', 'important')
        }
    }
    measure() {
        if (this.disposed || !this.doc) return
        const root = this.doc.documentElement, body = this.doc.body ?? root
        const range = this.doc.createRange(); range.selectNodeContents(body)
        // scrollHeight/scrollWidth are never smaller than the iframe viewport. Measure from a
        // one-pixel extent, otherwise every short/empty chapter accidentally occupies a full page.
        if (this.vertical) this.iframe.style.width = '1px'
        else this.iframe.style.height = '1px'
        const rect = range.getBoundingClientRect()
        // A background image has no intrinsic DOM extent. Keep illustrated section canvases
        // at least one viewport long; ordinary short text still uses its measured extent.
        const minimum = publicationBackground(this.doc) ? (this.vertical ? this.#width : this.#height) : 1
        const extent = Math.max(minimum, Math.ceil(this.vertical ? Math.max(root.scrollWidth, rect.width) : Math.max(root.scrollHeight, rect.height)))
        const changed = Math.abs(extent - this.extent) >= 1
        const before = changed ? this.#onResize?.('before') : null
        this.extent = extent
        if (this.vertical) {
            this.element.style.width = extent + 'px'; this.element.style.height = this.#height + 'px'
            this.iframe.style.width = extent + 'px'
        } else {
            this.element.style.height = extent + 'px'; this.iframe.style.height = extent + 'px'
        }
        if (changed) this.#onResize?.('after', before)
    }
    async setStyles(styles) {
        this.#styles = styles
        if (!this.doc || this.disposed) return
        this.#applyStyles(); this.#frameLayout()
        await settleFonts(this.doc)
        if (!this.disposed) this.measure()
    }
    async resize(width, height) {
        this.#width = width; this.#height = height
        this.iframe.style.width = width + 'px'; this.iframe.style.height = height + 'px'
        if (!this.vertical) this.element.style.width = width + 'px'
        this.#frameLayout(); await settleFonts(this.doc)
        if (!this.disposed) this.measure()
    }
    #release() { if (this.#src) { this.#section.unload?.(this.#src); this.#src = null } }
    destroy() {
        if (this.disposed) return
        this.disposed = true
        this.#observer.disconnect()
        this.#rejectLoad?.(abortError())
        this.element.remove()
        this.iframe.src = 'about:blank'
        this.#release()
    }
}
