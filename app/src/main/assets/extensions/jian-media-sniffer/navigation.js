// SPDX-License-Identifier: Apache-2.0
// Keep page initiated new-window navigation in the current browser tab.
(() => {
  let enabled = true;
  let restoreOpen = null;
  function setLinkTarget(link) {
    if (!(link instanceof HTMLAnchorElement) || !link.hasAttribute('href')) return;
    if ((link.getAttribute('target') || '').toLowerCase() === '_blank') link.setAttribute('target', '_self');
  }
  function normalizeLinks(root = document) {
    root.querySelectorAll?.('a[target="_blank"], area[target="_blank"]').forEach(setLinkTarget);
  }
  function installWindowOpenGuard() {
    if (restoreOpen) return;
    try {
      const page = window.wrappedJSObject;
      const descriptor = Object.getOwnPropertyDescriptor(page, 'open');
      if (!descriptor?.configurable || typeof descriptor.value !== 'function') return;
      const original = descriptor.value;
      const replacement = exportFunction(function (url) {
        if (!enabled) return original.apply(this, arguments);
        if (typeof url === 'string' && url.length > 0) page.location.href = url;
        return null;
      }, window);
      Object.defineProperty(page, 'open', {...descriptor, value: replacement});
      restoreOpen = () => {
        if (Object.getOwnPropertyDescriptor(page, 'open')?.value === replacement) Object.defineProperty(page, 'open', descriptor);
        restoreOpen = null;
      };
    } catch (_) { restoreOpen = null; }
  }
  function configure(value) {
    enabled = value !== false;
    if (enabled) { normalizeLinks(); installWindowOpenGuard(); } else restoreOpen?.();
  }
  browser.runtime.sendMessage({kind:'guardVideo'}).then(configure).catch(() => {});
  browser.runtime.onMessage.addListener(message => { if (message?.kind === 'sniffState') configure(message.guardVideo); });
  const observe = () => new MutationObserver(records => {
    if (!enabled) return;
    for (const record of records) for (const node of record.addedNodes) if (node.nodeType === Node.ELEMENT_NODE) { setLinkTarget(node); normalizeLinks(node); }
  }).observe(document.documentElement, {childList:true, subtree:true});
  if (document.documentElement) observe(); else window.addEventListener('DOMContentLoaded', observe, {once:true});
  window.addEventListener('click', event => {
    if (!enabled || !event.isTrusted || event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
    setLinkTarget(event.composedPath().find(el => el instanceof HTMLAnchorElement));
  }, true);
  window.addEventListener('pagehide', () => restoreOpen?.());
})();
