(function () {
  'use strict';
  if (window.__ereadDisplay) return;
  window.__ereadDisplay = true;
  const script = document.currentScript;
  const base = new URL('.', script.src);
  const original = new WeakMap();
  const dictionaries = new Map();
  let revision = '', mode = 'ORIGINAL', dictionary = null, busy = false;
  let scheduled = false;
  const style = document.createElement('style');
  style.id = 'eread-user-display';
  document.head.appendChild(style);
  function notify(url) {
    // Readium 3.4's document bridge routes this through the same HyperlinkListener as book links.
    if (window.gestures && typeof window.gestures.onLinkActivated === 'function') {
      window.gestures.onLinkActivated(url, '');
    }
  }
  function convert(value) {
    if (!dictionary) return value;
    let result = '';
    for (let i = 0; i < value.length;) {
      const bucket = dictionary[value.charAt(i)];
      let replacement = null, consumed = 1;
      if (bucket) for (const pair of bucket) {
        if (value.startsWith(pair[0], i)) { replacement = pair[1]; consumed = pair[0].length; break; }
      }
      result += replacement === null ? value.charAt(i) : replacement;
      i += consumed;
    }
    return result;
  }
  function applyText() {
    const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
    const groups = [];
    let node;
    while ((node = walker.nextNode())) {
      const parent = node.parentElement;
      if (!parent || parent.closest('script,style,code,pre,textarea,input,svg,math,[data-eread-ui]')) continue;
      if (parent.closest('[id^="r2-"], [class^="r2-decoration"], [data-decoration-id]')) continue;
      if (!original.has(node)) original.set(node, node.nodeValue);
      const block = parent.closest('p,h1,h2,h3,h4,h5,h6,li,blockquote,figcaption,dt,dd,div,section,article,body');
      let group = groups[groups.length - 1];
      if (!group || group.block !== block) { group = {block: block, nodes: []}; groups.push(group); }
      group.nodes.push(node);
    }
    // Convert an entire semantic block, then split by unchanged UTF-16 boundaries. Inline tags
    // such as 头<em>发</em> keep phrase context without changing the original DOM or Locator offsets.
    for (const group of groups) {
      const source = group.nodes.map(function (textNode) { return original.get(textNode); }).join('');
      const converted = convert(source);
      let offset = 0;
      for (const textNode of group.nodes) {
        const length = original.get(textNode).length;
        const value = converted.slice(offset, offset + length);
        if (textNode.nodeValue !== value) textNode.nodeValue = value;
        offset += length;
      }
    }
  }
  function scheduleText() {
    if (scheduled || mode === 'ORIGINAL') return;
    scheduled = true;
    requestAnimationFrame(function () { scheduled = false; applyText(); });
  }
  const observer = new MutationObserver(scheduleText);
  function cssColor(value) {
    const n = value >>> 0;
    return 'rgba(' + ((n >>> 16) & 255) + ',' + ((n >>> 8) & 255) + ',' + (n & 255) + ',' + ((n >>> 24) / 255) + ')';
  }
  async function update() {
    if (busy || document.hidden) return;
    busy = true;
    try {
      const response = await fetch(new URL('style.json', base), {cache: 'no-store'});
      if (!response.ok) return;
      const settings = await response.json();
      const nextRevision = JSON.stringify(settings);
      if (revision === nextRevision) return;
      let nextDictionary = null;
      if (settings.conversion !== 'ORIGINAL') {
        if (!dictionaries.has(settings.conversion)) {
          const res = await fetch(new URL(settings.conversion + '.json', base), {cache: 'force-cache'});
          if (!res.ok) return;
          dictionaries.set(settings.conversion, await res.json());
        }
        nextDictionary = dictionaries.get(settings.conversion);
      }
      const theme = 'html,body{background-color:' + cssColor(settings.background) + '!important;}';
      const foreground = settings.overrideColors ? 'body,body :not(img):not(svg):not(image){color:' + cssColor(settings.foreground) + '!important;background-color:transparent!important;}' : '';
      const weight = settings.bold ? 'body p,body li,body blockquote,body span{font-weight:700!important;}' : '';
      // Fixed-layout pages keep their viewport geometry. Reflowable margins are handled by Compose/Readium.
      const image = settings.backgroundImage ? 'html{isolation:isolate;}html::before{content:"";position:fixed;inset:-' + (settings.imageBlur * 3) + 'px;background:url("' + new URL('background?v=' + encodeURIComponent(settings.imageRevision), base).href + '") center/cover no-repeat;filter:blur(' + settings.imageBlur + 'px);opacity:' + settings.imageOpacity + ';pointer-events:none;z-index:-1;}body{background:transparent!important;}' : '';
      style.textContent = theme + foreground + weight + image;
      mode = settings.conversion; dictionary = nextDictionary;
      observer.disconnect(); applyText();
      observer.observe(document.body, {subtree: true, childList: true});
      revision = nextRevision;
      requestAnimationFrame(function () { requestAnimationFrame(function () {
        notify('eread://style-applied?revision=' + settings.revision + '&document=' + encodeURIComponent(document.location.href));
      }); });
    } catch (_) { /* A closed session or navigation cancels the local request. */ }
    finally { busy = false; }
  }
  function sendImage(image) {
    const resource = image.currentSrc || image.getAttribute('src') || image.getAttribute('href') || image.getAttribute('xlink:href');
    if (!resource) return;
    notify('eread://image?resource=' + encodeURIComponent(new URL(resource, document.baseURI).href) + '&description=' + encodeURIComponent(image.getAttribute('alt') || ''));
  }
  // Link handling remains owned by Readium. Only unlinked image taps are promoted to preview links.
  document.addEventListener('click', function (event) {
    const target = event.target instanceof Element ? event.target : null;
    const image = target && target.closest('img,svg image');
    if (!image || image.closest('a')) return;
    const selection = window.getSelection();
    if (selection && !selection.isCollapsed) return;
    event.preventDefault(); event.stopImmediatePropagation(); sendImage(image);
  }, true);
  document.addEventListener('pointerdown', function () { notify('eread://user-input'); }, {passive: true});
  document.addEventListener('visibilitychange', function () { if (!document.hidden) update(); });
  function start() { update(); window.setInterval(update, 1000); }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start, {once: true}); else start();
})();
