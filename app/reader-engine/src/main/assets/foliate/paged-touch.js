// This controller is bound only to paginated content. Scrolled documents keep browser-native
// touch scrolling without a cancellable move listener. It never navigates before release.
export function mapPageInput(value, axis, contentVertical, rtl) {
    const mapped = axis === 'vertical' && rtl ? -value : value
    return { forward: axis === 'vertical' || !rtl ? value > 0 : value < 0,
        x: contentVertical ? 0 : mapped, y: contentVertical ? mapped : 0 }
}

export function pageGestureTarget(originPage, forward, pageCount) {
    const last = Math.max(1, pageCount - 2)
    const target = originPage + (forward ? 1 : -1)
    return { page: Math.max(1, Math.min(last, target)), section: target < 1 ? -1 : target > last ? 1 : 0 }
}

export class PagedTouchController {
    #options
    #state = null
    #targets = new Set()
    #clickTargets = new Set()
    #suppressClick = false
    get dragging() { return this.#state?.dragging ?? false }
    owns(target) { return !!target && this.#state?.owner === target }
    constructor(options) { this.#options = options }
    #start = event => {
        this.cancel()
        if (event.touches?.length !== 1 || this.#options.scale() !== 1 || this.#options.selected()) {
            this.cancel(true); return
        }
        this.#suppressClick = false
        if (!this.#options.enabled()) return
        if (event.target?.closest?.('input,textarea,select,button,video,audio,[contenteditable="true"]')) return
        const touch = event.touches[0]
        this.#state = { owner: event.currentTarget, id: touch.identifier, x: touch.screenX, y: touch.screenY,
            last: this.#options.axis() === 'vertical' ? touch.screenY : touch.screenX,
            time: event.timeStamp, distance: 0, direction: 0, velocity: 0, dragging: false, busy: false }
        this.#options.prepare?.()
    }
    #move = event => {
        const state = this.#state
        if (!state) return
        if (!this.#options.enabled() || event.touches?.length !== 1 || this.#options.scale() !== 1 || this.#options.selected()) {
            this.cancel(true); return
        }
        const touch = Array.from(event.touches).find(touch => touch.identifier === state.id)
        if (!touch) { this.cancel(true); return }
        const vertical = this.#options.axis() === 'vertical'
        const distance = vertical ? state.y - touch.screenY : state.x - touch.screenX
        const cross = vertical ? state.x - touch.screenX : state.y - touch.screenY
        if (!state.dragging) {
            if (event.timeStamp - state.time >= 500) { this.cancel(true); return }
            if (Math.abs(cross) > 8 && Math.abs(cross) >= Math.abs(distance)) { this.cancel(true); return }
            if (Math.abs(distance) <= 8) return
            state.dragging = true
            state.direction = Math.sign(distance)
            state.busy = this.#options.busy()
            this.#options.start(state.busy)
        }
        if (event.cancelable) event.preventDefault()
        const point = vertical ? touch.screenY : touch.screenX
        state.velocity = (state.last - point) / Math.max(1, event.timeStamp - state.time)
        state.last = point
        state.time = event.timeStamp
        // Returning through the origin is not a new direction until the opposite movement
        // clears the same touch slop. Clamp the neutral region to rest, without swapping pages.
        if (distance * state.direction < -8) state.direction = -state.direction
        const projected = state.direction * Math.max(0, distance * state.direction)
        const delta = projected - state.distance
        state.distance = projected
        if (!state.busy) this.#options.move(delta)
    }
    #end = event => {
        const state = this.#state
        if (!state) return
        if (event.touches?.length || !this.#options.enabled() || this.#options.scale() !== 1 || this.#options.selected()) {
            this.cancel(true); return
        }
        if (!Array.from(event.changedTouches ?? []).some(touch => touch.identifier === state.id)) { this.cancel(true); return }
        this.#state = null
        if (!state.dragging) {
            if (event.timeStamp - state.time >= 500) this.#suppressClick = true
            this.#options.finished?.(); return
        }
        this.#suppressClick = true
        if (Math.abs(state.distance) <= 8) { this.#options.cancel(state.busy); this.#options.finished?.(); return }
        if (event.timeStamp - state.time > 80) state.velocity = 0
        this.#options.end({ velocity: state.velocity, distance: state.distance, busy: state.busy })
        this.#options.finished?.()
    }
    #cancel = () => this.cancel(true)
    #click = event => {
        if (!this.#suppressClick || event.detail === 0) return
        this.#suppressClick = false
        event.preventDefault()
        event.stopImmediatePropagation()
    }
    #clearClick = event => { if (event.touches?.length === 1) this.#suppressClick = false }
    watchClicks(target) {
        if (!target || this.#clickTargets.has(target)) return
        // Install before host/link click handlers, even while input is paused. Rebinding touchmove
        // later must not move this suppressor behind a native edge-tap callback.
        this.#clickTargets.add(target)
        target.addEventListener('touchstart', this.#clearClick, { passive: true })
        target.addEventListener('click', this.#click, true)
    }
    unwatchClicks(target) {
        if (!this.#clickTargets.delete(target)) return
        target.removeEventListener('touchstart', this.#clearClick)
        target.removeEventListener('click', this.#click, true)
    }
    bind(target) {
        if (!target || this.#targets.has(target)) return
        this.watchClicks(target)
        this.#targets.add(target)
        target.addEventListener('touchstart', this.#start, { passive: true })
        target.addEventListener('touchmove', this.#move, { passive: false })
        target.addEventListener('touchend', this.#end, { passive: true })
        target.addEventListener('touchcancel', this.#cancel, { passive: true })
    }
    unbind(target) {
        if (!this.#targets.delete(target)) return
        target.removeEventListener('touchstart', this.#start)
        target.removeEventListener('touchmove', this.#move)
        target.removeEventListener('touchend', this.#end)
        target.removeEventListener('touchcancel', this.#cancel)
        if (!this.#state?.owner || this.#state.owner === target) this.cancel()
    }
    cancel(suppressClick = false) {
        const state = this.#state
        this.#state = null
        if (suppressClick || state?.dragging) this.#suppressClick = true
        if (state?.dragging) this.#options.cancel(state.busy)
        if (state) this.#options.finished?.()
    }
    destroy() {
        for (const target of Array.from(this.#targets)) this.unbind(target)
        for (const target of Array.from(this.#clickTargets)) this.unwatchClicks(target)
    }
}
