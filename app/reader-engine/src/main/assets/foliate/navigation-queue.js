// A renderer owns one in-flight navigation and one pending intent. Superseded pending callers
// finish normally; failure cannot strand the lock. The host disables touch before awaiting idle.
export class NavigationQueue {
    #running = false
    #pending = null
    #closed = false
    #idle = Promise.resolve()
    #finishIdle
    get busy() { return this.#running }
    get idle() { return this.#idle }
    run(action, gesture = false) {
        if (this.#closed) return Promise.reject(new DOMException('阅读器已关闭', 'AbortError'))
        return new Promise((resolve, reject) => {
            const task = { action, gesture, resolve, reject }
            if (this.#running) {
                // A page gesture cannot overtake an already accepted explicit location.
                if (gesture && this.#pending && !this.#pending.gesture) { resolve(); return }
                this.#pending?.resolve()
                this.#pending = task
            } else {
                this.#running = true
                this.#idle = new Promise(resolve => { this.#finishIdle = resolve })
                void this.#drain(task)
            }
        })
    }
    async #drain(task) {
        try {
            while (task && !this.#closed) {
                try { task.resolve(await task.action()) } catch (error) { task.reject(error) }
                task = this.#pending
                this.#pending = null
            }
        } finally {
            this.#running = false
            this.#finishIdle?.()
        }
    }
    clearGesture() {
        if (this.#pending?.gesture) { this.#pending.resolve(); this.#pending = null }
    }
    close() {
        this.#closed = true
        this.#pending?.resolve()
        this.#pending = null
    }
}
