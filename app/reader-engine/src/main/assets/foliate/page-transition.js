const durations = { DIRECT: 120, PARALLAX: 140, FOLD: 260 }
export const transitionDuration = (effect, from = 0, to = 1) => durations[effect] * Math.abs(to - from)
export function foldGeometry(width, height, progress, sign) {
    const cut = width * (1 - progress * .18)
    const bow = Math.sin(Math.PI * progress) * width * .07 * .18
    const top = cut + bow * .18, middle = cut - bow * .55
    const x = value => sign > 0 ? value : width - value
    const front = `M${x(0)} 0 L${x(top)} 0 Q${x(middle)} ${height / 2} ${x(top)} ${height} L${x(0)} ${height} Z`
    const back = `M${x(top)} 0 Q${x(middle)} ${height / 2} ${x(top)} ${height} `
        + `Q${x(top - bow * 1.25)} ${height * .82} ${x(cut - bow * .9)} ${height / 2} `
        + `Q${x(top - bow * 1.25)} ${height * .18} ${x(top)} 0 Z`
    return { front, back, crease: x(cut), lift: Math.sin(Math.PI * progress) }
}

// These are live document surfaces, not PixelCopy/canvas images. Geometry is measured once;
// the frame loop writes only transforms/clips/opacity and has no layout or bridge reads.
export class PageTransition {
    #stage
    #from
    #to
    #back
    #effect
    #vertical
    #sign
    #width
    #height
    #progress = 0
    #drawFrame
    #animation
    #resolve
    #metrics = { frames: 0, intervals: 0, sumMs: 0, maxMs: 0, over25ms: 0 }
    #shadow = document.createElement('div')
    #tint = document.createElement('div')
    #light = document.createElement('div')
    constructor(stage, { from, to, back, effect, vertical, sign, paper, progress = 0 }) {
        this.#stage = stage; this.#from = from; this.#to = to; this.#back = back
        this.#effect = effect; this.#vertical = vertical; this.#sign = sign
        const bounds = stage.getBoundingClientRect(); this.#width = bounds.width; this.#height = bounds.height
        for (const [slot, z] of [[to, 1], [from, 2], [back, 3]]) if (slot) {
            Object.assign(slot.element.style, { visibility: 'visible', opacity: '1', zIndex: String(z), willChange: 'transform', pointerEvents: 'none' })
            // Existing touches stay targeted at their document until up/cancel. New touches hit
            // the stable deck stage; making the outgoing browsing context inert could cancel them.
            slot.element.inert = slot !== from
        }
        Object.assign(this.#shadow.style, { position: 'absolute', pointerEvents: 'none', zIndex: '4', opacity: '0',
            background: `linear-gradient(${vertical ? 'to bottom' : sign > 0 ? 'to right' : 'to left'},transparent,rgba(0,0,0,.26))` })
        stage.append(this.#shadow)
        if (back) {
            Object.assign(this.#tint.style, { position: 'absolute', inset: '0', background: paper || '#f6f1e5', pointerEvents: 'none' })
            Object.assign(this.#light.style, { position: 'absolute', inset: '0', pointerEvents: 'none',
                background: `linear-gradient(${sign > 0 ? 'to right' : 'to left'},rgba(0,0,0,.20),rgba(255,255,255,.10),rgba(0,0,0,.16))` })
            back.element.append(this.#tint, this.#light)
        }
        // A prepared surface may join an in-flight edge drag. Its first paint must already
        // match that drag, rather than snapping to zero until the next render RAF.
        this.#draw(Math.max(0, Math.min(1, progress)))
    }
    get progress() { return this.#progress }
    get metrics() { return { ...this.#metrics } }
    render(progress) {
        this.#progress = Math.max(0, Math.min(1, progress))
        if (document.hidden) { this.#draw(this.#progress); return }
        if (this.#drawFrame) return
        this.#drawFrame = requestAnimationFrame(() => { this.#drawFrame = null; this.#draw(this.#progress) })
    }
    #translate(value) { return this.#vertical ? `translate3d(0,${value}px,0)` : `translate3d(${value}px,0,0)` }
    #draw(progress) {
        this.#progress = progress
        const extent = this.#vertical ? this.#height : this.#width, sign = this.#sign
        this.#from.element.style.transform = this.#translate(-sign * extent * progress)
        this.#to.element.style.transform = this.#translate(sign * (this.#effect === 'DIRECT' ? extent : this.#effect === 'PARALLAX' ? 12 : 0) * (1 - progress))
        const edge = sign > 0 ? extent * (1 - progress) : extent * progress
        Object.assign(this.#shadow.style, this.#vertical ? { left: '0', right: '0', top: edge - 26 + 'px', height: '26px' }
            : { top: '0', bottom: '0', left: edge - (sign > 0 ? 26 : 0) + 'px', width: '26px' })
        this.#shadow.style.opacity = this.#effect === 'DIRECT' ? '0' : String(Math.sin(Math.PI * progress))
        if (this.#effect === 'FOLD' && this.#back) {
            const geometry = foldGeometry(this.#width, this.#height, progress, sign)
            this.#from.element.style.clipPath = `path('${geometry.front}')`
            Object.assign(this.#back.element.style, { transform: this.#translate(-sign * extent * progress), clipPath: `path('${geometry.back}')` })
            this.#back.renderer.style.transformOrigin = '0 0'
            this.#back.renderer.style.transform = `translateX(${geometry.crease * 2}px) scaleX(-1)`
            this.#tint.style.opacity = String(.18 + progress * .37)
            this.#light.style.opacity = String(geometry.lift)
        }
    }
    finish(to = 1) {
        if (this.#resolve) this.finishNow(to)
        const from = this.#progress, duration = transitionDuration(this.#effect, from, to)
        if (duration < 1 || document.hidden) { this.#draw(to); return Promise.resolve(to === 1) }
        return new Promise(resolve => {
            this.#resolve = resolve
            let start, last
            const step = time => {
                if (!this.#resolve) return
                this.#metrics.frames++
                if (last != null) {
                    const delta = time - last
                    this.#metrics.intervals++; this.#metrics.sumMs += delta
                    this.#metrics.maxMs = Math.max(this.#metrics.maxMs, delta)
                    if (delta > 25) this.#metrics.over25ms++
                }
                last = time
                start ??= time
                const fraction = Math.min(1, (time - start) / duration)
                this.#draw(from + (to - from) * (1 - (1 - fraction) ** 3))
                if (fraction >= 1 || document.hidden) this.finishNow(to)
                else this.#animation = requestAnimationFrame(step)
            }
            this.#animation = requestAnimationFrame(step)
        })
    }
    finishNow(to = 1) {
        if (this.#animation) cancelAnimationFrame(this.#animation)
        this.#animation = null
        this.#draw(to)
        const resolve = this.#resolve; this.#resolve = null; resolve?.(to === 1)
    }
    destroy() {
        if (this.#drawFrame) cancelAnimationFrame(this.#drawFrame)
        if (this.#animation) cancelAnimationFrame(this.#animation)
        const resolve = this.#resolve; this.#resolve = null; resolve?.(false)
        for (const slot of [this.#from, this.#to, this.#back]) if (slot) {
            Object.assign(slot.element.style, { transform: '', clipPath: '', willChange: '', zIndex: '', visibility: 'hidden' })
            slot.renderer.style.transform = ''; slot.renderer.style.transformOrigin = ''
        }
        this.#shadow.remove(); this.#tint.remove(); this.#light.remove()
    }
}
