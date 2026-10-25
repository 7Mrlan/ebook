import { EPUB } from './epub.js'

// Prefetch owns raw bytes only. It must not call section.load(), whose Blob references belong
// to the renderer. Keeping at most two small chapters bounds abandoned far-seek work.
export async function makeNativeBook(base) {
    const response = await fetch(base + '/archive.json')
    if (!response.ok) throw new Error('无法读取 EPUB 资源索引')
    const sizes = await response.json()
    const pending = new Map()
    const prefetched = new Map()
    const decoder = new TextDecoder()
    let disposed = false
    const read = (name, required = true) => {
        if (disposed) return Promise.reject(new Error('阅读会话已关闭'))
        if (pending.has(name)) {
            const task = pending.get(name)
            task.required ||= required
            return task.promise
        }
        if (prefetched.has(name)) return prefetched.get(name)
        const controller = new AbortController()
        const task = { controller, required, promise: null }
        const promise = fetch(base + '/entry?name=' + encodeURIComponent(name), { signal: controller.signal })
            .then(response => {
                if (!response.ok) throw new Error('无法读取章节资源：' + name)
                return response.arrayBuffer()
            }).finally(() => { if (pending.get(name) === task) pending.delete(name) })
        task.promise = promise
        pending.set(name, task)
        return promise
    }
    const loader = {
        loadText: async name => sizes[name] == null ? null : decoder.decode(await read(name)),
        loadBlob: async name => sizes[name] == null ? null : new Blob([await read(name)]),
        getSize: name => sizes[name] ?? 0,
    }
    const book = await new EPUB(loader).init()
    return {
        book,
        prefetch(name) {
            if (disposed || !name || sizes[name] == null || sizes[name] > 512 * 1024 || prefetched.has(name)) return
            const promise = read(name, false)
            prefetched.set(name, promise)
            while (prefetched.size > 2) {
                const first = prefetched.keys().next().value
                const task = pending.get(first)
                if (task && !task.required) { pending.delete(first); task.controller.abort() }
                prefetched.delete(first)
            }
            promise.catch(() => { if (prefetched.get(name) === promise) prefetched.delete(name) })
        },
        clear() {
            for (const [name, task] of pending) if (!task.required) { pending.delete(name); task.controller.abort() }
            prefetched.clear()
        },
        dispose() {
            disposed = true
            for (const task of pending.values()) task.controller.abort()
            pending.clear()
            prefetched.clear()
            book.destroy()
        },
    }
}
