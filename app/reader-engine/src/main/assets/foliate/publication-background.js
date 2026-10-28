import { captureReaderColors } from './reader-colors.js'

// A document owns its authored canvas for its lifetime. Capture before reader CSS is inserted;
// sampling the rendered centre later confuses cards and the reader's paper with publication art.
const backgrounds = new WeakMap()
export function capturePublicationBackground(doc) {
    if (backgrounds.has(doc)) return backgrounds.get(doc)
    const computed = element => element && doc.defaultView.getComputedStyle(element)
    const body = computed(doc.body), root = computed(doc.documentElement)
    const source = body && (body.backgroundImage !== 'none' || body.backgroundColor !== 'rgba(0, 0, 0, 0)') ? body : root
    const background = source?.backgroundImage && source.backgroundImage !== 'none' ? source.background : null
    backgrounds.set(doc, background)
    if (background) {
        doc.documentElement.setAttribute('data-eread-publisher-background', '')
        // Paint exactly once on the owning surface, spanning its reading margins. Leaving the
        // same image on body would repeat/shrink the artwork with the constrained text column.
        for (const element of [doc.documentElement, doc.body])
            element?.style.setProperty('background', 'none', 'important')
    }
    captureReaderColors(doc)
    return background
}
export const publicationBackground = doc => backgrounds.get(doc) ?? null
