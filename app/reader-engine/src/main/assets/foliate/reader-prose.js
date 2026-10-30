// Prose spacing belongs to each bounded live document. Capture once before its first override;
// temporary declarations and boundary rules never alter text nodes or publication/CFI paths.
const documents = new WeakMap()
const excluded = 'h1,h2,h3,h4,h5,h6,header,footer,nav,figure,figcaption,table,pre,code,ruby,rt,rp,sup,sub,svg,math,script,style,noscript,template,button,input,textarea,select,[aria-hidden="true"],[data-eread-generated],#eread-overlays'
const prose = 'p,li,blockquote,dd,dt,div,section,article,body'
const snapshot = (element, name) => [element.style.getPropertyValue(name), element.style.getPropertyPriority(name)]
const restore = (element, name, [value, priority]) => value
    ? element.style.setProperty(name, value, priority) : element.style.removeProperty(name)
const transparent = value => value === 'rgba(0, 0, 0, 0)' || value === 'transparent'
const marginNames = element => Array.from(element.style).filter(name => /^margin(?:-|$)/.test(name))
function captureMargins(element) {
    if (!marginNames(element).length) return ''
    const copy = element.ownerDocument.createElementNS('http://www.w3.org/1999/xhtml', 'span').style
    copy.cssText = element.style.cssText
    for (const name of Array.from(copy)) if (!/^margin(?:-|$)/.test(name)) copy.removeProperty(name)
    // Preserve shorthand var()/calc() and logical/physical order; individual computed
    // longhands can be empty while a shorthand is awaiting variable substitution.
    return copy.cssText
}

function refreshBoundaries(doc, state) {
    if ((!state.enabled && !state.layoutEnabled) || !state.protected.length) {
        state.protectedStyle?.remove(); state.protectedStyle = null
        for (const { element, attribute } of state.protected) {
            if (attribute === null) element.removeAttribute('data-eread-tracking-boundary')
            else element.setAttribute('data-eread-tracking-boundary', attribute)
        }
        return
    }
    const layer = state.protectedStyle ?? doc.createElementNS('http://www.w3.org/1999/xhtml', 'style')
    layer.setAttribute('data-eread-generated', 'prose')
    layer.textContent = state.protected.map(({ element }, index) => {
        element.setAttribute('data-eread-tracking-boundary', String(index))
        return `:where([data-eread-tracking-boundary="${index}"]){` +
            (state.enabled && state.protected[index].trackingBoundary ? `letter-spacing:${state.boundarySpacing[index]};` : '') +
            (state.layoutEnabled && state.protected[index].layoutBoundary ? 'line-height:normal;' : '') + '}'
    }).join('\n')
    if (!layer.isConnected) doc.head?.prepend(layer)
    state.protectedStyle = layer
}

function cleanupInline(state) {
    const cleaned = new Set()
    for (const { element, hadStyle } of [...state.entries, ...state.blocks]) {
        if (cleaned.has(element)) continue
        cleaned.add(element)
        if (!hadStyle && element.getAttribute('style') === '') element.removeAttribute('style')
    }
}

export function captureProseStyles(doc) {
    if (documents.has(doc)) return
    const state = { enabled: false, loose: false, layoutEnabled: false, entries: [], blocks: [], protected: [], layoutNodes: [] }
    documents.set(doc, state)
    if (!doc.body || doc.documentElement.hasAttribute('data-eread-publisher-background')) return
    const styles = new Map(), targets = new Set(), blocks = new Set(), protectedRoots = new Set()
    const computed = element => {
        if (!styles.has(element)) styles.set(element, doc.defaultView.getComputedStyle(element))
        return styles.get(element)
    }
    const walker = doc.createTreeWalker(doc.body, NodeFilter.SHOW_TEXT)
    let node
    while ((node = walker.nextNode())) {
        if (!node.nodeValue.trim()) continue
        const element = node.parentElement
        if (!element?.style) continue
        const protectedRoot = element.closest(excluded)
        if (protectedRoot) {
            // An annotation/SVG inside a prose paragraph must not inherit that paragraph's
            // new spacing. Headings outside prose keep the existing reader heading policy.
            if (protectedRoot.closest('p,li,blockquote,dd,dt') && !protectedRoot.matches('script,style,noscript,template'))
                protectedRoots.add(protectedRoot)
            continue
        }
        const block = element.closest(prose)
        if (!block) continue
        // Mixed loose text/ornament containers cannot safely share one tracking override.
        if (block.matches('div,section,article,body') && block.querySelector(excluded)) continue
        let protectedLayout = false
        for (let ancestor = element; ancestor && ancestor !== doc.body; ancestor = ancestor.parentElement) {
            const css = computed(ancestor)
            const type = ancestor.getAttributeNS('http://www.idpf.org/2007/ops', 'type') || ancestor.getAttribute('epub:type') || ''
            if (css.position === 'absolute' || css.position === 'fixed' || css.cssFloat !== 'none' ||
                /(?:^|\s)(?:noteref|footnote|endnote|titlepage|cover|toc)(?:\s|$)/.test(type) ||
                /^(?:doc-noteref|doc-footnote|doc-endnote|doc-pagebreak|heading)$/.test(ancestor.getAttribute('role') || '') ||
                css.backgroundImage !== 'none' || css.display.startsWith('inline') && !transparent(css.backgroundColor)) {
                protectedRoots.add(ancestor)
                protectedLayout = true; break
            }
        }
        if (protectedLayout) continue
        if (/^(?:center|right|end)$/.test(computed(block).textAlign)) { protectedRoots.add(block); continue }
        if (element !== doc.body || doc.body.children.length === 0) targets.add(element)
        blocks.add(block)
    }
    state.entries = [...targets].map(element => ({ element, original: snapshot(element, 'letter-spacing'), hadStyle: element.hasAttribute('style') }))
    state.blocks = [...blocks].map(element => ({ element, original: snapshot(element, 'text-align'),
        last: snapshot(element, 'text-align-last'), justify: computed(element).textAlign === 'justify',
        justifyLast: computed(element).textAlignLast === 'justify', hadStyle: element.hasAttribute('style') }))
    state.protected = [...protectedRoots].map(element => ({ element,
        attribute: element.getAttribute('data-eread-tracking-boundary') }))
    state.layoutNodes = [...new Set([...targets, ...blocks])].map(element => ({ element,
        original: snapshot(element, 'line-height') }))
    const layoutElements = new Set(state.layoutNodes.map(node => node.element))
    const hasAncestor = (element, set) => {
        for (let parent = element.parentElement; parent; parent = parent.parentElement) if (set.has(parent)) return true
        return false
    }
    // Protect only descendants of prose we actually change. A standalone title or figure
    // has no new inheritance to isolate and must not acquire even a fallback typography rule.
    state.protected = state.protected.map(boundary => ({ ...boundary,
        trackingBoundary: hasAncestor(boundary.element, targets), layoutBoundary: hasAncestor(boundary.element, layoutElements) }))
        .filter(boundary => boundary.trackingBoundary || boundary.layoutBoundary)
    for (const block of state.blocks) if (block.element.matches('p,li,blockquote')) {
        // A paragraph owns its margin family while the reader preference is active. Preserve
        // physical/logical declaration order so restoring does not invert !important precedence.
        block.margins = captureMargins(block.element)
    }
}

export function applyReaderProseLayout(doc, rootStyle = doc.defaultView.getComputedStyle(doc.documentElement)) {
    const enabled = !!rootStyle.getPropertyValue('--eread-prose-leading').trim() &&
        !!rootStyle.getPropertyValue('--eread-prose-paragraph-gap').trim()
    if (!documents.has(doc)) {
        if (!enabled) return
        captureProseStyles(doc)
    }
    const state = documents.get(doc)
    if (state.layoutEnabled === enabled) return
    for (const { element, original } of state.layoutNodes) {
        if (enabled) element.style.setProperty('line-height', 'var(--eread-prose-leading)', 'important')
        else restore(element, 'line-height', original)
    }
    for (const { element, margins } of state.blocks) if (margins !== undefined) {
        if (enabled) {
            // Appending logical edges after authored physical !important edges guarantees the
            // chosen gap. Restore the complete original margin order when releasing ownership.
            for (const name of ['margin-block-start', 'margin-block-end']) {
                element.style.removeProperty(name)
                element.style.setProperty(name, 'var(--eread-prose-paragraph-gap)', 'important')
            }
        } else {
            for (const name of marginNames(element)) element.style.removeProperty(name)
            element.style.cssText += margins
        }
    }
    state.layoutEnabled = enabled
    refreshBoundaries(doc, state)
    if (!enabled) cleanupInline(state)
}

export function applyReaderTracking(doc, css) {
    const enabled = css.includes('--eread-prose-tracking:') && css.includes('--eread-tracking-loose:1')
    // Body has no reader tracking rule: until this point author letter-spacing/alignment are
    // untouched. Zero tracking needs no independent scan; leading/gap share the same snapshot.
    if (!documents.has(doc)) {
        if (!enabled) return
        captureProseStyles(doc)
    }
    const state = documents.get(doc)
    const loose = enabled
    if (state.enabled === enabled && state.loose === loose) return
    if (state.enabled !== enabled) {
        if (enabled) state.boundarySpacing = state.protected.map(({ element }) => doc.defaultView.getComputedStyle(element).letterSpacing)
        for (const { element, original } of state.entries) {
            if (enabled) element.style.setProperty('letter-spacing', 'var(--eread-prose-tracking)', 'important')
            else restore(element, 'letter-spacing', original)
        }
    }
    for (const { element, original, last, justify, justifyLast } of state.blocks) {
        if (justify) {
            if (loose) element.style.setProperty('text-align', 'start', 'important')
            else restore(element, 'text-align', original)
        }
        if (justifyLast) {
            if (loose) element.style.setProperty('text-align-last', 'auto', 'important')
            else restore(element, 'text-align-last', last)
        }
    }
    state.enabled = enabled; state.loose = loose
    refreshBoundaries(doc, state)
    if (!enabled) cleanupInline(state)
}
