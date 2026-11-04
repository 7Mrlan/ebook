import { ScrollFrame, adjacentIndex, abortError, nextFrame, idleTask } from './surface-utils.js'
import { getVisibleRange } from './paginator.js'
import { NavigationQueue } from './navigation-queue.js'

// Native scrolling spans real chapter frames. Only a local window exists: a far seek rebuilds
// it around a CFI, never around guessed heights for the entire spine.
export class Continuous extends HTMLElement {
    #root = this.attachShadow({ mode: 'closed' })
    #viewport = document.createElement('div')
    #stack = document.createElement('div')
    #slots = new Map()
    #active = null
    #styles = ['', '']
    #queue = new NavigationQueue()
    #closed = false
    #generation = 0
    #vertical = false
    #reverse = false
    #input = true
    #reference = null
    #tick = null
    #lastReport = 0
    #endTimer
    #cancelWarm
    #warming = false
    #observer
    #styleReady = Promise.resolve()
    #width = 0
    #height = 0
    #resizeTimer
    #compensating = 0
    #compensation = null
    #fillDone = Promise.resolve()
    #fillCancelled
    #seeking = false
    #seekCancelled
    #tail = document.createElement('div')
    constructor() {
        super()
        const style = document.createElement('style')
        style.textContent = ':host{display:block;position:relative;width:100%;height:100%;overflow:hidden} '
            + '.viewport{position:absolute;inset:0;overflow:auto;overscroll-behavior:contain;overflow-anchor:none} '
            + '.stack{display:flex;flex-direction:column;min-width:100%;min-height:100%;position:relative;box-sizing:border-box}'
        this.#viewport.className = 'viewport'; this.#stack.className = 'stack'
        this.#tail.style.flex = '0 0 auto'; this.#stack.append(this.#tail)
        this.#viewport.append(this.#stack); this.#root.append(style, this.#viewport)
        this.#viewport.addEventListener('scroll', () => {
            if (this.#closed || this.#tick) return
            // No DOM Range or bridge work per pixel. The compositor scrolls immediately; a
            // bounded-rate position update and cached extents drive the chapter window.
            const update = () => {
                this.#tick = null
                if (this.#closed) return
                const now = performance.now()
                if (this.#primary() !== this.#active || now - this.#lastReport > 180) this.flushLocation()
                this.#scheduleWarm()
            }
            if (document.hidden) { this.#tick = -1; queueMicrotask(update) }
            else this.#tick = requestAnimationFrame(update)
            clearTimeout(this.#endTimer)
            this.#endTimer = setTimeout(() => { if (!this.#closed) { this.flushLocation(); this.#scheduleWarm() } }, 100)
        }, { passive: true })
        this.#observer = new ResizeObserver(() => this.#resize())
        this.#observer.observe(this.#viewport)
    }
    open(book) { this.book = book; this.sections = book.sections }
    get inputEnabled() { return this.#input }
    set inputEnabled(value) {
        if (this.#input === !!value) return
        this.#input = !!value
        if (!this.#input) void this.#cancelPreparation()
        else this.#scheduleWarm()
    }
    interrupt() { this.#seekCancelled?.(); void this.#cancelPreparation() }
    whenIdle() { return Promise.all([this.#queue.idle, this.#fillDone]) }
    async prepareVisible() { await this.#styleReady; await this.#active?.frame.ready }
    get readyForPresentation() { return !!this.#active?.ready }
    get canRetain() { return !!this.#active?.ready && !this.#queue.busy && !this.#seeking && !this.#compensating }
    get scrollElement() { return this.#viewport }
    get layoutStats() { return { active: this.#active?.index, warming: this.#warming, generation: this.#generation,
        slots: [...this.#slots.values()].map(slot => ({ index: slot.index, ready: slot.ready, mounted: slot.mounted, extent: slot.frame.extent })) } }
    #size() { return this.#vertical ? this.#viewport.clientWidth : this.#viewport.clientHeight }
    #start() { return this.#vertical ? (this.#reverse ? -this.#viewport.scrollLeft : this.#viewport.scrollLeft) : this.#viewport.scrollTop }
    #setStart(value) { if (this.#vertical) this.#viewport.scrollLeft = this.#reverse ? -value : value; else this.#viewport.scrollTop = value }
    #ordered() { return [...this.#slots.values()].filter(slot => slot.mounted).sort((a, b) => a.index - b.index) }
    #offset(slot) { let n = 0; for (const item of this.#ordered()) { if (item === slot) break; n += item.frame.extent } return n }
    isSectionInViewport(index) {
        const slot = this.#slots.get(index)
        if (!slot?.ready || !slot.mounted) return false
        const start = this.#start(), offset = this.#offset(slot)
        return offset < start + this.#size() && offset + slot.frame.extent > start
    }
    captureEditViewport() {
        const slot = this.#primary()
        if (!slot?.ready || this.#closed || this.#seeking) return null
        const offset = Math.max(0, this.#start() - this.#offset(slot))
        return { index: slot.index, offset, fraction: offset / Math.max(1, slot.frame.extent),
            width: this.#viewport.clientWidth, height: this.#viewport.clientHeight,
            vertical: this.#vertical, reverse: this.#reverse }
    }
    matchesEditViewport(viewport) {
        return Number.isFinite(viewport?.offset) && viewport.offset >= 0 &&
            Math.abs(viewport.width - this.#viewport.clientWidth) <= 1 &&
            Math.abs(viewport.height - this.#viewport.clientHeight) <= 1
    }
    #captureExpected() {
        const pending = this.#compensation
        const ref = pending?.ref ?? this.#reference
        const baseline = pending ? pending.afterScroll : ref?.scroll
        return ref && !ref.slot.frame.disposed ? { ...ref, coordinate: ref.coordinate - (this.#start() - baseline), scroll: this.#start() } : null
    }
    #coordinate(ref) {
        if (!ref.range) return this.#offset(ref.slot) + ref.local - this.#start()
        const rect = ref.range.getBoundingClientRect(), frame = ref.slot.frame.element.getBoundingClientRect()
        const viewport = this.#viewport.getBoundingClientRect()
        return this.#vertical ? (this.#reverse ? viewport.right - frame.left - rect.right : frame.left + rect.left - viewport.left)
            : frame.top + rect.top - viewport.top
    }
    #alignCompensation(pending) {
        if (this.#closed || pending.generation !== this.#generation || pending.ref.slot.frame.disposed || !pending.ref.slot.mounted) return
        const expected = pending.ref.coordinate - (this.#start() - pending.afterScroll)
        const difference = this.#coordinate(pending.ref) - expected
        if (Number.isFinite(difference) && Math.abs(difference) > .5) this.#setStart(this.#start() + difference)
        // Keep the user's scroll delta distinct from our own correction, including a second
        // warm-frame insertion before the queued refinement runs.
        pending.ref = { ...pending.ref, coordinate: expected }
        pending.afterScroll = this.#start()
    }
    #finishCompensation(pending = this.#compensation) {
        if (!pending || pending !== this.#compensation) return
        this.#compensation = null; this.#compensating = 0
        if (!this.#closed && pending.generation === this.#generation && !pending.ref.slot.frame.disposed && pending.ref.slot.mounted) {
            this.#alignCompensation(pending)
            this.#rememberReference(pending.ref.slot, pending.ref.range)
        }
        pending.resolve()
    }
    #compensate(ref) {
        if (!ref || this.#closed || ref.slot.frame.disposed) return Promise.resolve()
        const previous = this.#compensation
        if (previous && previous.generation === this.#generation && previous.ref.slot === ref.slot && previous.ref.range === ref.range) {
            previous.ref = ref; previous.afterScroll = this.#start()
            this.#alignCompensation(previous)
            return previous.promise
        }
        this.#finishCompensation()
        let resolve
        const pending = { ref, afterScroll: this.#start(), generation: this.#generation,
            promise: new Promise(done => { resolve = done }), resolve: null }
        pending.resolve = resolve
        this.#compensation = pending; this.#compensating = 1
        // Prepending a ready chapter changes offsets immediately. Correct before yielding so
        // Chromium cannot paint the displaced current chapter for one frame; refine after layout.
        this.#alignCompensation(pending)
        void nextFrame().then(() => this.#finishCompensation(pending))
        return pending.promise
    }
    #cancelPreparation(keep = null) {
        this.#cancelWarm?.(); this.#cancelWarm = null
        this.#fillCancelled?.(); this.#fillCancelled = null
        this.#finishCompensation()
        clearTimeout(this.#resizeTimer)
        this.#generation++
        for (const slot of [...this.#slots.values()]) if (!slot.mounted && slot !== keep) {
            this.#slots.delete(slot.index); slot.frame.destroy()
        }
        return this.#fillDone
    }
    #rememberReference(slot, range) {
        const scroll = this.#start()
        // Image-only pages still need a reference when warm-up prepends another section.
        const ref = { slot, range: range?.cloneRange() ?? null, scroll, local: scroll - this.#offset(slot) }
        ref.coordinate = this.#coordinate(ref); this.#reference = ref
    }
    #create(index) {
        if (this.#slots.has(index)) return this.#slots.get(index)
        const generation = this.#generation
        const bounds = this.#viewport.getBoundingClientRect()
        this.#width = bounds.width; this.#height = bounds.height
        const slot = { index, frame: null, mounted: false, ready: false, generation }
        slot.frame = new ScrollFrame({ section: this.sections[index], width: Math.max(1, bounds.width), height: Math.max(1, bounds.height),
            styles: this.#styles,
            onLoad: doc => {
                if (this.#closed || generation !== this.#generation) return
                this.dispatchEvent(new CustomEvent('load', { detail: { doc, index } }))
                this.dispatchEvent(new CustomEvent('create-overlayer', { detail: { doc, index,
                    attach: overlayer => {
                        slot.overlayer = overlayer
                        Object.assign(overlayer.element.style, { position: 'absolute', inset: '0', pointerEvents: 'none' })
                        slot.frame.element.append(overlayer.element)
                    } } }))
            },
            onResize: (phase, ref) => {
                if (!slot.mounted || this.#slots.get(index) !== slot) return null
                if (phase === 'before') return this.#captureExpected()
                this.#compensate(ref)
            },
        })
        const next = [...this.#slots.values()].filter(item => item.index > index).sort((a, b) => a.index - b.index)[0]
        this.#slots.set(index, slot)
        // Place the empty iframe in final spine order before assigning src. Moving an already
        // loaded iframe (even within one parent) recreates its browsing context in Chromium.
        next ? this.#stack.insertBefore(slot.frame.element, next.frame.element) : this.#stack.insertBefore(slot.frame.element, this.#tail)
        slot.readyPromise = slot.frame.start().then(() => {
            if (this.#closed || generation !== this.#generation || this.#slots.get(index) !== slot) { slot.frame.destroy(); throw abortError() }
            slot.ready = true
            return slot
        }).catch(error => { slot.frame.destroy(); if (this.#slots.get(index) === slot) this.#slots.delete(index); throw error })
        return slot
    }
    async #mount(slot, preserve = true) {
        if (slot.mounted) return
        const ref = preserve ? this.#captureExpected() : null
        slot.mounted = true
        Object.assign(slot.frame.element.style, { position: 'relative', visibility: 'visible', maxWidth: 'none', maxHeight: 'none' })
        this.#updateTail()
        await this.#compensate(ref)
        this.dispatchEvent(new CustomEvent('load', { detail: { doc: slot.frame.doc, index: slot.index } }))
    }
    #configureAxis(slot) {
        this.#vertical = slot.frame.vertical; this.#reverse = slot.frame.reverse
        this.#stack.style.flexDirection = this.#vertical ? 'row' : 'column'
        this.#viewport.style.direction = this.#vertical && this.#reverse ? 'rtl' : 'ltr'
        this.#stack.style.minWidth = '100%'; this.#stack.style.minHeight = '100%'
    }
    #updateTail() {
        const last = this.#ordered().at(-1)
        const pad = last && adjacentIndex(this.sections, last.index, 1) == null ? Math.max(0, this.#size() - last.frame.extent) : 0
        this.#tail.style.width = this.#vertical ? pad + 'px' : '1px'
        this.#tail.style.height = this.#vertical ? '1px' : pad + 'px'
    }
    #clear(except = null) {
        void this.#cancelPreparation(except)
        for (const slot of this.#slots.values()) if (slot !== except) slot.frame.destroy()
        this.#slots = except ? new Map([[except.index, except]]) : new Map()
        this.#active = except
        this.#reference = null; this.#updateTail()
    }
    goTo(target) {
        return this.#queue.run(async () => {
            const resolved = await target
            if (this.#closed || !this.sections[resolved?.index]) throw abortError()
            this.#seeking = true
            await this.#cancelPreparation()
            let cancel
            const cancelled = new Promise(resolve => { cancel = () => resolve(null) })
            this.#seekCancelled = cancel
            let slot, far
            try {
                slot = this.#slots.get(resolved.index); far = !slot
                if (far) slot = this.#create(resolved.index)
                const ready = await Promise.race([slot.readyPromise, cancelled])
                if (!ready || this.#closed) throw abortError()
                // The old window remains visible and leased until the new document and fonts are
                // ready. Failed seeks remove only their preparation frame, never the old current.
                if (far) this.#clear(slot)
                if (far || !this.#active || this.#vertical !== slot.frame.vertical || this.#reverse !== slot.frame.reverse) this.#configureAxis(slot)
                await this.#mount(slot, false); this.#active = slot; this.#updateTail()
                await this.#styleReady
                const doc = slot.frame.doc
                const anchor = typeof resolved.anchor === 'function' ? resolved.anchor(doc) : resolved.anchor ?? 0
                const viewport = resolved.editViewport
                if (this.matchesEditViewport(viewport) && viewport.vertical === this.#vertical && viewport.reverse === this.#reverse)
                    await this.#restoreEditViewport(slot, viewport.offset, cancelled)
                else await this.#scrollAnchor(slot, anchor)
                this.flushLocation()
            } catch (error) {
                if (far && slot && !slot.mounted) { this.#slots.delete(slot.index); slot.frame.destroy() }
                throw error
            } finally {
                if (this.#seekCancelled === cancel) this.#seekCancelled = null
                this.#seeking = false; this.#scheduleWarm()
            }
        })
    }
    async #restoreEditViewport(slot, savedOffset, cancelled) {
        const offset = Math.min(savedOffset, Math.max(0, slot.frame.extent - 1))
        // A fresh renderer has only the top section. Mount enough following content before
        // setting scrollTop, otherwise the browser clamps the offset back toward the cover.
        let room = slot.frame.extent - offset
        let index = slot.index
        for (let loaded = 0; room < this.#size() && loaded < 32; loaded++) {
            index = adjacentIndex(this.sections, index, 1)
            if (index == null) break
            const next = await Promise.race([this.#create(index).readyPromise, cancelled])
            if (!next || this.#closed) throw abortError()
            if (next.frame.vertical !== this.#vertical || next.frame.reverse !== this.#reverse) break
            await this.#mount(next, false)
            room += next.frame.extent
        }
        this.#setStart(this.#offset(slot) + offset)
        await nextFrame()
    }
    async #scrollAnchor(slot, anchor) {
        if (anchor?.getBoundingClientRect) {
            const rect = anchor.getBoundingClientRect()
            const offset = this.#vertical ? (this.#reverse ? slot.frame.extent - rect.right : rect.left) : rect.top
            this.#setStart(this.#offset(slot) + Math.max(0, offset))
        } else this.#setStart(this.#offset(slot) + Math.max(0, Math.min(1, Number(anchor) || 0)) * slot.frame.extent)
        await nextFrame()
    }
    scrollToAnchor(anchor) { return this.#queue.run(async () => { if (this.#active) { await this.#scrollAnchor(this.#active, anchor); this.flushLocation() } }) }
    #primary() {
        const position = this.#start() + .5
        let offset = 0
        const ordered = this.#ordered()
        for (const slot of ordered) { if (offset + slot.frame.extent > position) return slot; offset += slot.frame.extent }
        return ordered.at(-1) ?? null
    }
    flushLocation() {
        if (this.#closed || this.#compensating) return
        const slot = this.#primary()
        if (!slot?.ready || !slot.frame.doc?.body) return
        this.#active = slot
        const start = Math.max(0, this.#start() - this.#offset(slot))
        const end = Math.min(slot.frame.extent, start + this.#size())
        const map = this.#vertical ? (this.#reverse ? ({ left, right }) => ({ left: slot.frame.extent - right, right: slot.frame.extent - left }) : x => x)
            : ({ top, bottom }) => ({ left: top, right: bottom })
        const range = getVisibleRange(slot.frame.doc, start, Math.max(start, end), map)
        this.#rememberReference(slot, range)
        this.#lastReport = performance.now()
        const maximum = this.#vertical ? this.#viewport.scrollWidth - this.#viewport.clientWidth : this.#viewport.scrollHeight - this.#viewport.clientHeight
        const atBookEnd = adjacentIndex(this.sections, slot.index, 1) == null && this.#start() >= maximum - 1
        const fraction = atBookEnd ? 1 : Math.max(0, Math.min(1, start / slot.frame.extent))
        this.dispatchEvent(new CustomEvent('relocate', { detail: { reason: 'scroll', index: slot.index, range, fraction, size: 0 } }))
    }
    #scheduleWarm() {
        if (this.#closed || !this.#input || this.#seeking || this.#warming || this.#cancelWarm || !this.#active) return
        this.#cancelWarm = idleTask(() => { this.#cancelWarm = null; void this.#fill() })
    }
    async #fill(force = false) {
        if (this.#warming) return this.#fillDone
        if (this.#closed || this.#seeking || !this.#active || !force && !this.#input) return
        this.#warming = true
        let finish
        this.#fillDone = new Promise(resolve => { finish = resolve })
        let cancel
        const cancelled = new Promise(resolve => { cancel = () => resolve(null) })
        this.#fillCancelled = cancel
        const generation = this.#generation
        try {
            if (this.#primary() !== this.#active) this.flushLocation()
            await this.#trim()
            // Two viewport look-ahead in each direction. Ordinary chapters use a small window;
            // very short chapters may fill more frames so the viewport can actually scroll.
            // Short chapters fill more slots; a large chapter does not trigger whole-book layout.
            for (const direction of [1, -1]) {
                if (this.#closed || generation !== this.#generation) return
                let slot = this.#active, distance = direction > 0 ? this.#offset(slot) + slot.frame.extent - (this.#start() + this.#size())
                    : this.#start() - this.#offset(slot)
                while (!this.#closed && generation === this.#generation && distance < this.#size() * 2) {
                    const index = adjacentIndex(this.sections, slot.index, direction)
                    if (index == null) break
                    if (!this.#slots.has(index) && this.#slots.size >= 12 && !(await this.#makeRoom(direction))) {
                        const extent = this.#ordered().reduce((sum, item) => sum + item.frame.extent, 0)
                        const minimum = Math.max(1, Math.min(...this.#ordered().map(item => item.frame.extent)))
                        const visibleLimit = Math.min(256, Math.max(12, Math.ceil(this.#size() * 3 / minimum)))
                        if (this.#slots.size >= visibleLimit || extent >= this.#size() * 2) break
                    }
                    const next = await Promise.race([this.#create(index).readyPromise, cancelled])
                    if (!next || generation !== this.#generation || this.#closed || !force && !this.#input) return
                    if (next.frame.vertical !== this.#vertical || next.frame.reverse !== this.#reverse) {
                        next.frame.destroy(); this.#slots.delete(index); break
                    }
                    await this.#mount(next); distance += next.frame.extent; slot = next
                }
            }
            if (generation === this.#generation && !this.#closed) await this.#trim()
        } catch (error) {
            if (!this.#closed && error.name !== 'AbortError') this.dispatchEvent(new CustomEvent('background-error', { detail: error }))
        } finally {
            this.#warming = false
            if (this.#fillCancelled === cancel) this.#fillCancelled = null
            finish()
            if (!this.#closed && generation !== this.#generation) this.#scheduleWarm()
        }
    }
    async #trim() {
        if (!this.#active) return
        const ref = this.#captureExpected(), start = this.#start(), size = this.#size()
        const candidates = this.#ordered().filter(slot => slot !== this.#active &&
            (this.#offset(slot) + slot.frame.extent < start - size * 2 || this.#offset(slot) > start + size * 3))
        for (const slot of candidates) { this.#slots.delete(slot.index); slot.frame.destroy() }
        this.#updateTail()
        await this.#compensate(ref)
    }
    async #makeRoom(direction) {
        const start = this.#start(), end = start + this.#size()
        const ordered = this.#ordered()
        const candidate = direction > 0 ? ordered.find(slot => slot !== this.#active && this.#offset(slot) + slot.frame.extent < start)
            : ordered.toReversed().find(slot => slot !== this.#active && this.#offset(slot) > end)
        if (!candidate) return false
        const ref = this.#captureExpected(); this.#slots.delete(candidate.index); candidate.frame.destroy(); await this.#compensate(ref)
        return true
    }
    next(distance) { return this.#step(1, distance) }
    prev(distance) { return this.#step(-1, distance) }
    #step(direction, distance) {
        return this.#queue.run(async () => {
            await this.#fill(true)
            if (distance === 0) { this.flushLocation(); return }
            const before = this.#start()
            this.#setStart(Math.max(0, before + direction * (distance ?? this.#size())))
            await nextFrame(); this.flushLocation()
            if (Math.abs(this.#start() - before) < 1 && this.#active) {
                const index = adjacentIndex(this.sections, this.#active.index, direction)
                if (index != null) {
                    // Mixed writing axes cannot share a native scroll container; explicit chapter
                    // navigation recentres the bounded window without rewriting publisher direction.
                    this.#clear(); const slot = await this.#create(index).readyPromise
                    this.#configureAxis(slot); await this.#mount(slot, false); this.#active = slot
                    await this.#scrollAnchor(slot, direction < 0 ? 1 : 0); this.flushLocation()
                }
            }
        })
    }
    setStyles(styles) {
        if (JSON.stringify(styles) === JSON.stringify(this.#styles)) return
        this.#styles = styles
        if (!this.#active) return
        this.#clear(this.#active)
        this.#styleReady = this.#active.frame.setStyles(styles)
            .then(() => { if (!this.#closed) { this.flushLocation(); this.#scheduleWarm() } })
        this.#styleReady.catch(() => {})
    }
    #resize() {
        if (this.#closed || !this.#active) return
        const bounds = this.#viewport.getBoundingClientRect()
        if (Math.abs(bounds.width - this.#width) < 1 && Math.abs(bounds.height - this.#height) < 1) return
        clearTimeout(this.#resizeTimer)
        this.#resizeTimer = setTimeout(() => {
            if (this.#closed || !this.#active) return
            const range = this.#reference?.range?.cloneRange()
            this.#width = bounds.width; this.#height = bounds.height
            this.#clear(this.#active)
            this.#styleReady = this.#active.frame.resize(bounds.width, bounds.height).then(async () => {
                if (range && !this.#closed) await this.#scrollAnchor(this.#active, range)
                if (!this.#closed) { this.flushLocation(); this.#scheduleWarm() }
            })
            this.#styleReady.catch(() => {})
        }, 40)
    }
    getContents() {
        const active = this.#active
        return [...this.#slots.values()].filter(slot => slot.ready && !slot.frame.disposed)
            .sort((a, b) => (a === active ? -1 : b === active ? 1 : a.index - b.index))
            .map(slot => ({ doc: slot.frame.doc, index: slot.index, overlayer: slot.overlayer, visible: slot === active, ready: slot.ready }))
    }
    focusView() { this.#active?.frame.doc?.defaultView.focus() }
    destroy() {
        if (this.#closed) return
        this.#closed = true; this.#queue.close(); this.#observer.disconnect()
        if (this.#tick) cancelAnimationFrame(this.#tick)
        clearTimeout(this.#endTimer); clearTimeout(this.#resizeTimer); this.#clear(); this.#active = null
    }
}
customElements.define('foliate-continuous', Continuous)
