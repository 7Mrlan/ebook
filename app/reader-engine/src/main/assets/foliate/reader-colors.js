// Capture authored color ownership before reader CSS. Each live document owns its snapshots;
// the WeakMap releases them with the bounded renderer window, never with the whole publication.
const documents = new WeakMap()
const properties = ['color', '-webkit-text-fill-color']
const transparent = color => !color || color === 'transparent' ||
    /^rgba\(.+,\s*0(?:\.0+)?\)$/.test(color) || /\/\s*0(?:\.0+)?\)$/.test(color)

export function captureReaderColors(doc) {
    if (documents.has(doc)) return
    const state = { enabled: false, entries: [] }
    documents.set(doc, state)
    if (!doc.body || doc.documentElement.hasAttribute('data-eread-publisher-background')) return
    const pending = [{ element: doc.body, protectedInk: false }]
    while (pending.length) {
        const { element, protectedInk } = pending.pop()
        const tag = element.tagName.toUpperCase()
        if (!element.style || /^(SCRIPT|STYLE|NOSCRIPT|TEMPLATE)$/.test(tag)) continue
        const css = doc.defaultView.getComputedStyle(element)
        const surface = protectedInk || element !== doc.body && (element.namespaceURI !== 'http://www.w3.org/1999/xhtml' ||
            /^(IMG|VIDEO|AUDIO|CANVAS)$/.test(tag) || !transparent(css.backgroundColor) || css.backgroundImage !== 'none')
        state.entries.push({ element,
            original: properties.map(name => [element.style.getPropertyValue(name), element.style.getPropertyPriority(name)]),
            // Preserve every descendant's actual ink/fill pair. Pinning only the card root
            // would turn its inherited text-fill into one RGB value and flatten colored spans.
            ink: surface ? [css.color, css.webkitTextFillColor || css.color] : null })
        for (const child of element.children) pending.push({ element: child, protectedInk: surface })
    }
}

export function applyReaderColors(doc, enabled) {
    const state = documents.get(doc)
    if (!state || state.enabled === enabled) return
    state.enabled = enabled
    for (const { element, original, ink } of state.entries) {
        properties.forEach((name, index) => {
            if (enabled) {
                // Inline !important also defeats a book's inline black text/fill. The variable
                // changes once in reader CSS, so palette switches do not rescan the document.
                element.style.setProperty(name, ink?.[index] ?? 'var(--eread-reader-ink)', 'important')
            } else {
                const [value, priority] = original[index]
                if (value) element.style.setProperty(name, value, priority)
                else element.style.removeProperty(name)
            }
        })
    }
}
