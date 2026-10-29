import './paginator.js'
import { PagedTouchController, mapPageInput, pageGestureTarget } from './paged-touch.js'
import { NavigationQueue } from './navigation-queue.js'
import { adjacentIndex, settleFonts, abortError, nextFrame, idleTask } from './surface-utils.js'
import { PageTransition } from './page-transition.js'

// Six live viewport surfaces cover current/next/previous, the next/previous chapter boundary,
// and an optional mirror of current. They all live inside the same Android WebView.
// A surface owns its Paginator/section lease; promotion never reloads a ready document.
export class PageDeck extends HTMLElement {
    static observedAttributes = ['swipe-axis', 'page-effect', 'animated', 'paper']
    #root = this.attachShadow({ mode: 'closed' })
    #stage = document.createElement('div')
    #slots = new Set()
    #active = null
    #queue = new NavigationQueue()
    #closed = false
    #input = true
    #generation = 0
    #styles = ['', '']
    #styleReady = Promise.resolve()
    #styleRevision = 0
    #touchDocument = null
    #inputDocuments = new Set()
    #touch
    #distance = 0
    #dragging = false
    #dragToken = 0
    #preview = null
    #preparingPreview = null
    #transition = null
    #accepted = false
    #cancelTurn
    #cancelWarm
    #warming = false
    #warmRevision = 0
    #warmOwner = null
    #turnOwner = null
    #clock = 0
    #observer
    #width = 0
    #height = 0
    constructor() {
        super()
        const style = document.createElement('style')
        style.textContent = ':host{display:block;width:100%;height:100%;position:relative;overflow:hidden}.stage{position:absolute;inset:0;overflow:hidden;isolation:isolate}.surface{position:absolute;inset:0;overflow:hidden;visibility:hidden;pointer-events:none;background:var(--reader-paper,#fff)}.surface>foliate-paginator{position:absolute;inset:0;width:100%;height:100%}'
        this.#stage.className = 'stage'; this.#root.append(style, this.#stage)
        this.#touch = new PagedTouchController({
            axis: () => this.#axis(), enabled: () => this.#input && !this.#closed && !!this.#active,
            busy: () => this.#queue.busy, scale: () => globalThis.visualViewport?.scale ?? 1,
            selected: () => this.#active?.renderer.getContents()[0]?.doc.getSelection()?.isCollapsed === false,
            prepare: () => { if (this.#accepted) this.#transition?.finishNow(1); this.#scheduleWarm() },
            start: busy => {
                this.#distance = 0; this.#dragging = !busy; this.#dragToken++
                this.dispatchEvent(new Event('user-navigation'))
            },
            move: delta => { this.#distance += delta; this.#showDrag() },
            end: gesture => {
                this.#dragging = false
                const forward = this.#forward(gesture.distance)
                this.#queue.run(() => this.#turn(forward, gesture.busy ? 0 : Math.min(1, Math.abs(gesture.distance) / this.#extent())), true)
                    .catch(error => { if (!this.#closed && error.name !== 'AbortError') this.dispatchEvent(new CustomEvent('error', { detail: error })) })
            },
            cancel: busy => { if (!busy && !this.#accepted) this.#cancelPreview() },
            finished: () => this.#pruneInputDocuments(),
        })
        // The stage survives surface promotion. New touches during an animation can finish the
        // accepted turn and continue from this same input owner rather than a detached old iframe.
        this.#touch.bind(this.#stage)
        this.#stage.addEventListener('click', event => {
            if (!this.#input || this.#closed || event.defaultPrevented) return
            const bounds = this.#stage.getBoundingClientRect()
            const physicalX = (event.clientX - bounds.left) / Math.max(1, bounds.width)
            this.dispatchEvent(new CustomEvent('surface-tap', { detail: {
                x: this.book?.dir === 'rtl' ? 1 - physicalX : physicalX,
                y: (event.clientY - bounds.top) / Math.max(1, bounds.height),
            } }))
        })
        this.#observer = new ResizeObserver(() => {
            const rect = this.#stage.getBoundingClientRect()
            if (!this.#active || this.#closed || Math.abs(rect.width - this.#width) < 1 && Math.abs(rect.height - this.#height) < 1) return
            this.#width = rect.width; this.#height = rect.height
            this.interrupt(); this.#invalidateStandby(); this.#active.renderer.render(); this.#scheduleWarm()
        })
        this.#observer.observe(this.#stage)
    }
    open(book) { this.book = book; this.sections = book.sections }
    #axis() { return this.getAttribute('swipe-axis') === 'vertical' ? 'vertical' : 'horizontal' }
    #forward(distance) { return mapPageInput(distance, this.#axis(), false, this.book?.dir === 'rtl').forward }
    #extent() { return Math.max(1, this.#axis() === 'vertical' ? this.#height : this.#width) }
    #sign(forward) { return (forward ? 1 : -1) * (this.#axis() === 'horizontal' && this.book?.dir === 'rtl' ? -1 : 1) }
    #effect() {
        if (!this.hasAttribute('animated')) return 'DIRECT'
        const effect = this.getAttribute('page-effect') ?? 'DIRECT'
        return effect === 'FOLD' && (this.#axis() === 'vertical' || this.#active?.renderer.heads?.length > 1) ? 'DIRECT' : effect
    }
    get inputEnabled() { return this.#input }
    set inputEnabled(value) {
        if (this.#input === !!value) return
        this.#input = !!value
        if (!this.#input) { this.#touch.cancel(); this.#queue.clearGesture(); this.interrupt() }
        for (const slot of this.#slots) if (slot === this.#active && !this.#preview) {
            slot.element.style.pointerEvents = this.#input ? 'auto' : 'none'
            slot.element.inert = !this.#input
        }
        this.#bindInput()
    }
    interrupt() {
        if (this.#accepted && this.#transition) this.#transition.finishNow(1)
        else {
            this.#cancelTurn?.(); this.#cancelTurn = null
            this.#release(this.#turnOwner, true)
            if (!this.#accepted) this.#cancelPreview()
        }
    }
    whenIdle() { return this.#queue.idle }
    async prepareVisible() { await this.#styleReady; await this.#active?.readyPromise }
    get readyForPresentation() { return !!this.#active?.ready }
    get canRetain() { return !!this.#active?.ready && !this.#queue.busy && !this.#touch.dragging && !this.#accepted && !this.#preparingPreview }
    get layoutStats() { return { active: this.#active?.index, page: this.#active?.renderer.page, warming: this.#warming,
        slots: [...this.#slots].map(slot => ({ index: slot.index, page: slot.page, ready: slot.ready, disposed: slot.disposed })) } }
    attributeChangedCallback(name, old, value) {
        if (old === value || this.#closed) return
        if (name === 'paper') { this.#stage.style.setProperty('--reader-paper', value || '#fff'); return }
        this.#touch?.cancel(); this.interrupt()
        if (name !== 'animated') this.#scheduleWarm()
    }
    #bindInput() {
        const doc = this.#active?.renderer.getContents()[0]?.doc
        this.#touchDocument = doc
        this.#pruneInputDocuments()
        if (this.#input && doc && !this.#closed) { this.#touch.bind(doc); this.#inputDocuments.add(doc) }
    }
    #pruneInputDocuments() {
        for (const doc of [...this.#inputDocuments]) if ((!this.#input || doc !== this.#touchDocument) && !this.#touch.owns(doc)) {
            this.#touch.unbind(doc); this.#inputDocuments.delete(doc)
        }
        for (const slot of this.#slots) if (slot !== this.#active && !this.#touch.owns(slot.doc) && !this.#preview) {
            slot.element.style.visibility = 'hidden'; slot.element.style.opacity = '1'; slot.element.inert = true
        }
    }
    #showActive() {
        for (const slot of this.#slots) {
            const active = slot === this.#active
            const captured = this.#touch.owns(slot.doc)
            slot.element.style.visibility = active || captured ? 'visible' : 'hidden'
            slot.element.style.opacity = captured && !active ? '0' : '1'
            slot.element.style.pointerEvents = active && this.#input ? 'auto' : 'none'
            slot.element.inert = (!active && !captured) || !this.#input
            slot.element.setAttribute('aria-hidden', String(!active))
            slot.element.style.transform = ''; slot.element.style.clipPath = ''
        }
        this.#bindInput()
    }
    #owner(background = false) {
        return { background, generation: this.#generation, cancelled: false, accepted: false, slots: new Set() }
    }
    #valid(owner) { return !this.#closed && !owner.cancelled && owner.generation === this.#generation }
    #pin(owner, slot) {
        if (!owner || owner.slots.has(slot)) return
        owner.slots.add(slot); slot.owners.add(owner)
    }
    #release(owner, cancel = false) {
        if (!owner) return
        owner.cancelled ||= cancel
        for (const slot of owner.slots) slot.owners.delete(owner)
        owner.slots.clear()
        // A cancelled preparation owns no presentation. Destroy only unshared pending work;
        // another foreground request may already have borrowed that same section/font promise.
        if (cancel) for (const slot of [...this.#slots])
            if (slot !== this.#active && !slot.ready && !slot.owners.size) this.#drop(slot)
    }
    #stopWarm() {
        this.#release(this.#warmOwner, true)
    }
    #drop(slot) {
        if (!slot || slot.disposed) return
        slot.disposed = true
        const doc = slot.renderer.getContents()[0]?.doc
        if (doc) { this.#touch.unbind(doc); this.#touch.unwatchClicks(doc); this.#inputDocuments.delete(doc) }
        slot.renderer.destroy(); slot.element.remove(); this.#slots.delete(slot)
    }
    #invalidateStandby() {
        this.#touch.cancel(true)
        this.#generation++; this.#warmRevision++; this.#stopWarm(); this.#cancelWarm?.(); this.#cancelWarm = null
        for (const slot of [...this.#slots]) if (slot !== this.#active) this.#drop(slot)
    }
    #same(slot, target) {
        return !slot.disposed && slot.index === target.index && (target.page === 'last' ? slot.page === Math.max(1, slot.renderer.pages - 2)
            : slot.page === (target.page === 'first' ? 1 : target.page))
    }
    async #prepare(target, excluded, owner) {
        if (!this.#valid(owner)) throw abortError()
        const hit = [...this.#slots].find(slot => !excluded.includes(slot) && this.#same(slot, target) && slot.ready)
        const pending = [...this.#slots].find(slot => !excluded.includes(slot) && !slot.disposed && slot.target.index === target.index && slot.target.page === target.page && !slot.ready)
        const borrowed = hit ?? pending
        if (borrowed) {
            this.#pin(owner, borrowed)
            if (!owner.background) this.#stopWarm()
            borrowed.used = ++this.#clock
            const result = hit ?? await pending.readyPromise
            if (!this.#valid(owner) || result.disposed) throw abortError()
            return result
        }
        if (!owner.background) this.#stopWarm()
        const wanted = this.#warmTargets()
        const available = [...this.#slots].filter(slot => slot !== this.#active && !excluded.includes(slot) && !slot.owners.size && !this.#touch.owns(slot.doc))
        const kept = new Set()
        for (const target of wanted) {
            if (!target.mirror && [...kept].some(slot => this.#same(slot, target))) continue
            const match = [...this.#slots].filter(slot => slot.ready && !kept.has(slot)
                && (!target.mirror || slot !== (this.#accepted ? this.#preview.to : this.#active)) && this.#same(slot, target))
                .sort((a, b) => Number(!!b.owners.size) - Number(!!a.owners.size) || b.used - a.used)[0]
            if (match) kept.add(match)
        }
        let slot
        if (this.#slots.size >= 6) {
            // The full desired window survives each individual warm request. Foreground owners
            // also pin their target and mirror before awaits, so idle work cannot repurpose them.
            const candidates = available.filter(slot => !kept.has(slot))
            const victims = candidates.length ? candidates : owner.background ? [] : available
            const victim = victims.sort((a, b) => Number(b.index === target.index) - Number(a.index === target.index) || a.used - b.used)[0]
            if (!victim) throw abortError()
            if (victim.ready && victim.index === target.index) slot = victim
            else this.#drop(victim)
        }
        if (!slot) {
            const element = document.createElement('div'), renderer = document.createElement('foliate-paginator')
            element.className = 'surface'; element.inert = true; element.setAttribute('aria-hidden', 'true')
            renderer.setAttribute('surface-only', ''); renderer.setAttribute('flow', 'paginated'); renderer.inputEnabled = false
            element.append(renderer); this.#stage.append(element)
            slot = { element, renderer, index: target.index, page: 0, target, ready: false, used: ++this.#clock, disposed: false, owners: new Set(), revision: 0 }
            this.#slots.add(slot)
            renderer.addEventListener('load', event => {
                if (slot.disposed || this.#closed) return
                const old = slot.doc
                if (old && old !== event.detail.doc) this.#touch.unwatchClicks(old)
                slot.doc = event.detail.doc; this.#touch.watchClicks(slot.doc)
                this.dispatchEvent(new CustomEvent('load', { detail: event.detail }))
            })
            renderer.addEventListener('create-overlayer', event => {
                if (!slot.disposed && !this.#closed) this.dispatchEvent(new CustomEvent('create-overlayer', { detail: event.detail }))
            })
            renderer.addEventListener('relocate', event => {
                slot.detail = event.detail; slot.page = renderer.page
                if (slot === this.#active && !this.#preview && !this.#queue.busy && !slot.disposed)
                    this.dispatchEvent(new CustomEvent('relocate', { detail: slot.detail }))
            })
            renderer.open(this.book)
        }
        this.#pin(owner, slot)
        const generation = this.#generation, revision = ++slot.revision
        slot.ready = false; slot.index = target.index; slot.target = target; slot.used = ++this.#clock
        const current = slot
        slot.readyPromise = (async () => {
            current.renderer.setStyles(this.#styles)
            await current.renderer.goTo({ index: target.index, anchor: 0 })
            if (current.disposed || this.#closed || generation !== this.#generation || current.revision !== revision) throw abortError()
            await settleFonts(current.renderer.getContents()[0].doc)
            if (current.disposed || this.#closed || generation !== this.#generation || current.revision !== revision) throw abortError()
            const textPages = Math.max(1, current.renderer.pages - 2)
            const page = target.page === 'last' ? textPages : target.page === 'first' ? 1 : Math.max(1, Math.min(textPages, target.page))
            await current.renderer.goTo({ index: target.index, anchor: target.anchor ?? (textPages <= 1 ? 0 : (page - 1) / (textPages - 1)) })
            if (current.disposed || this.#closed || generation !== this.#generation || current.revision !== revision) throw abortError()
            current.page = current.renderer.page; current.ready = true
            return current
        })().catch(error => { if (current !== this.#active) this.#drop(current); throw error })
        const result = await slot.readyPromise
        if (!this.#valid(owner) || result.disposed) throw abortError()
        return result
    }
    #target(forward) {
        const current = this.#active
        if (!current) return null
        const target = pageGestureTarget(current.renderer.page, forward, current.renderer.pages)
        if (!target.section) return { index: current.index, page: target.page }
        const index = adjacentIndex(this.sections, current.index, target.section)
        return index == null ? null : { index, page: forward ? 'first' : 'last' }
    }
    #warmTargets() {
        const active = this.#accepted && this.#preview ? this.#preview.to : this.#active
        if (!active) return []
        const targets = []
        for (const forward of [true, false]) {
            const target = pageGestureTarget(active.renderer.page, forward, active.renderer.pages)
            const index = target.section ? adjacentIndex(this.sections, active.index, target.section) : active.index
            if (index != null) targets.push({ index, page: target.section ? forward ? 'first' : 'last' : target.page })
        }
        for (const direction of [1, -1]) {
            const index = adjacentIndex(this.sections, active.index, direction)
            if (index != null) targets.push({ index, page: direction > 0 ? 'first' : 'last', boundary: true })
        }
        if (this.#effect() === 'FOLD') targets.push({ index: active.index, page: active.renderer.page, mirror: true })
        return targets
    }
    #scheduleWarm(dirty = true) {
        if (dirty) this.#warmRevision++
        if (this.#closed || this.#cancelWarm || this.#warming || !this.#active) return
        this.#cancelWarm = idleTask(() => { this.#cancelWarm = null; void this.#warm() })
    }
    async #warm() {
        if (this.#warming || this.#closed || !this.#active || this.#dragging || this.#preparingPreview && !this.#accepted || this.#queue.busy && !this.#accepted) return
        this.#warming = true
        const revision = this.#warmRevision, owner = this.#owner(true)
        this.#warmOwner = owner
        const targets = this.#warmTargets()
        try {
            for (const target of targets) {
                if (!this.#valid(owner) || this.#dragging || this.#queue.busy && !this.#accepted) return
                // While an accepted animation runs, only independent chapter boundaries warm.
                // Preparing/moving the foreground pair remains exclusively owned by its turn.
                if (this.#queue.busy && !target.boundary) continue
                const excluded = target.mirror ? [this.#accepted ? this.#preview.to : this.#active] : []
                await this.#prepare(target, excluded, owner)
            }
        } catch (error) {
            if (!this.#closed && error.name !== 'AbortError') this.dispatchEvent(new CustomEvent('background-error', { detail: error }))
        } finally {
            this.#release(owner); if (this.#warmOwner === owner) this.#warmOwner = null
            this.#warming = false
            // Invalidations and cancellation only dirty this revision. A completed unchanged
            // warm never schedules itself, avoiding an idle retry loop when all slots are pinned.
            if (!this.#closed && revision !== this.#warmRevision) this.#scheduleWarm(false)
        }
    }
    #showDrag() {
        if (!this.#dragging || !this.#active || !this.hasAttribute('animated')) return
        if (Math.abs(this.#distance) < .001) {
            if (this.#transition) this.#transition.render(0)
            else this.#active.element.style.transform = ''
            return
        }
        const forward = this.#forward(this.#distance), progress = Math.min(1, Math.abs(this.#distance) / this.#extent())
        if (this.#preview?.forward === forward && this.#transition) { this.#transition.render(progress); return }
        if (this.#preparingPreview?.forward === forward) return
        const token = ++this.#dragToken
        this.#release(this.#preparingPreview?.owner, true)
        this.#release(this.#preview?.owner, true)
        this.#transition?.destroy(); this.#transition = null; this.#preview = null
        const target = this.#target(forward)
        if (!target) return
        // The real current page responds immediately even on a cold target, but does not expose
        // a full blank viewport. A warm target switches to the full live two-page presentation.
        const sign = this.#sign(forward), resistance = Math.min(.04, progress)
        this.#active.element.style.transform = this.#axis() === 'vertical' ? `translateY(${-sign * resistance * this.#height}px)` : `translateX(${-sign * resistance * this.#width}px)`
        const owner = this.#owner()
        const promise = this.#preparePresentation(forward, owner)
        this.#preparingPreview = { forward, promise, owner }
        void promise.then(preview => {
            if (!this.#dragging || token !== this.#dragToken || this.#closed) return
            if (!preview) { this.#release(owner, true); return }
            this.#preview = preview
            this.#startTransition(preview, Math.min(1, Math.abs(this.#distance) / this.#extent()))
        }).catch(error => { if (!owner.accepted) this.#release(owner, true); if (!this.#closed && error.name !== 'AbortError') this.dispatchEvent(new CustomEvent('background-error', { detail: error })) })
            .finally(() => { if (this.#preparingPreview?.promise === promise) this.#preparingPreview = null })
    }
    async #preparePresentation(forward, owner) {
        const from = this.#active, descriptor = this.#target(forward)
        if (!descriptor) return null
        this.#pin(owner, from)
        const to = await this.#prepare(descriptor, [], owner)
        if (!this.#valid(owner)) throw abortError()
        const effect = this.#effect()
        const back = effect === 'FOLD' ? await this.#prepare({ index: from.index, page: from.renderer.page }, [from, to], owner) : null
        if (!this.#valid(owner)) throw abortError()
        return { from, to, back, forward, effect, owner }
    }
    #startTransition(preview, progress = 0) {
        if (!preview) return
        this.#transition?.destroy()
        this.#transition = new PageTransition(this.#stage, { ...preview, effect: preview.effect, vertical: this.#axis() === 'vertical',
            sign: this.#sign(preview.forward), paper: this.getAttribute('paper'), progress })
    }
    #cancelPreview() {
        this.#dragToken++; this.#dragging = false
        if (!this.#preparingPreview?.owner.accepted) this.#release(this.#preparingPreview?.owner, true)
        this.#preparingPreview = null
        if (!this.#preview?.owner.accepted) this.#release(this.#preview?.owner, true)
        this.#transition?.destroy(); this.#transition = null; this.#preview = null
        this.#showActive()
        this.#scheduleWarm()
    }
    async #turn(forward, progress = 0) {
        if (this.#closed || !this.#active) throw abortError()
        const started = performance.now(), generation = this.#generation
        const preparing = this.#preparingPreview?.forward === forward ? this.#preparingPreview : null
        const existing = this.#preview?.forward === forward ? this.#preview : null
        const owner = existing?.owner ?? preparing?.owner ?? this.#owner()
        // Release accepts this intent independently of the next touch's drag token. Explicit
        // interruption still cancels this owner until a ready animation can settle immediately.
        owner.accepted = true; this.#turnOwner = owner
        let cancel
        const cancelled = new Promise(resolve => { cancel = () => resolve(null) })
        this.#cancelTurn = cancel
        try {
            const preview = existing ?? await Promise.race([preparing?.promise ?? this.#preparePresentation(forward, owner), cancelled])
            this.#cancelTurn = null
            if (!preview || !this.#valid(owner)) return
            this.#preview = preview; this.#accepted = true
            if (!this.#transition) this.#startTransition(preview, progress)
            this.#scheduleWarm()
            const preparedAt = performance.now()
            if (this.hasAttribute('animated')) {
                this.#transition.render(progress)
                await this.#transition.finish(1)
            }
            if (!this.#valid(owner) || generation !== this.#generation) throw abortError()
            this.#active = preview.to
            this.dispatchEvent(new CustomEvent('turn-timing', { detail: { effect: preview.effect, prepareMs: preparedAt - started,
                animateMs: performance.now() - preparedAt, totalMs: performance.now() - started,
                frameMetrics: this.#transition.metrics,
                crossChapter: preview.from.index !== preview.to.index } }))
        } finally {
            this.#cancelTurn = null; this.#release(owner)
            if (this.#turnOwner === owner) this.#turnOwner = null
            this.#transition?.destroy(); this.#transition = null; this.#preview = null; this.#accepted = false
            if (!this.#closed) { this.#showActive(); this.flushLocation()
                this.dispatchEvent(new CustomEvent('load', { detail: { doc: this.#active.doc, index: this.#active.index } }))
                this.#scheduleWarm()
            }
        }
    }
    next() { return this.#queue.run(() => this.#turn(true)) }
    prev() { return this.#queue.run(() => this.#turn(false)) }
    goTo(target) {
        return this.#queue.run(async () => {
            const resolved = await target
            if (!this.sections[resolved?.index] || this.#closed) throw abortError()
            this.#cancelPreview()
            const owner = this.#owner()
            let slot
            try {
                if (this.#active?.index === resolved.index) {
                    slot = this.#active
                    await slot.renderer.goTo(resolved); await settleFonts(slot.renderer.getContents()[0].doc)
                    slot.renderer.flushLocation(); slot.page = slot.renderer.page
                } else {
                    slot = await this.#prepare({ index: resolved.index, page: 'first' }, [], owner)
                    await slot.renderer.goTo(resolved); slot.renderer.flushLocation(); slot.page = slot.renderer.page
                }
                if (!this.#valid(owner) || slot.disposed) throw abortError()
                this.#active = slot; this.#showActive(); this.flushLocation()
                const rect = this.#stage.getBoundingClientRect(); this.#width = rect.width; this.#height = rect.height
                this.dispatchEvent(new CustomEvent('load', { detail: { doc: slot.doc, index: slot.index } }))
                this.#scheduleWarm()
            } finally { this.#release(owner) }
        })
    }
    flushLocation() {
        if (!this.#active?.ready || this.#closed) return
        this.#active.renderer.flushLocation()
        if (this.#active.detail) this.dispatchEvent(new CustomEvent('relocate', { detail: this.#active.detail }))
    }
    scrollToAnchor(anchor, select) {
        return this.#queue.run(async () => { if (this.#active) { await this.#active.renderer.scrollToAnchor(anchor, select); this.flushLocation() } })
    }
    setStyles(styles) {
        if (JSON.stringify(styles) === JSON.stringify(this.#styles)) return
        this.#styles = styles; this.interrupt(); this.#invalidateStandby()
        if (!this.#active) return
        const active = this.#active, revision = ++this.#styleRevision
        active.ready = false; active.renderer.setStyles(styles)
        this.#styleReady = settleFonts(active.renderer.getContents()[0].doc).then(() => {
            if (!this.#closed && revision === this.#styleRevision && active === this.#active) { active.ready = true; active.renderer.flushLocation(); this.#scheduleWarm() }
        })
        this.#styleReady.catch(() => {})
    }
    // A failed font can leave the active layout unready. Font replacement must still reach
    // that live document so a subsequent valid family can recover without reopening the book.
    getLoadedDocuments() { return [...this.#slots].filter(slot => !slot.disposed && slot.doc).map(slot => slot.doc) }
    getContents() {
        const active = this.#active
        return [...this.#slots].filter(slot => slot.ready && !slot.disposed)
            .sort((a, b) => a === active ? -1 : b === active ? 1 : a.used - b.used)
            .flatMap(slot => slot.renderer.getContents().map(content => ({ ...content, visible: slot === active, ready: true })))
    }
    focusView() { this.#active?.renderer.focusView() }
    destroy() {
        if (this.#closed) return
        this.#closed = true; this.#generation++; this.#stopWarm()
        this.#release(this.#turnOwner, true); this.#release(this.#preparingPreview?.owner, true); this.#release(this.#preview?.owner, true)
        this.#cancelTurn?.(); this.#queue.close(); this.#cancelWarm?.()
        this.#transition?.destroy(); this.#touch.destroy(); this.#observer.disconnect()
        for (const slot of [...this.#slots]) this.#drop(slot)
        this.#active = null
    }
}
customElements.define('foliate-page-deck', PageDeck)
