// SPDX-License-Identifier: Apache-2.0
(() => {
  const group = '[role="tablist"],nav,[role="navigation"],.nav-tabs,.tabs,.UnderlineNav-body';
  const selected = '[aria-selected="true"],[aria-current="page"],[aria-current="true"],.selected,.active';
  const interactive = 'input,select,textarea,video,audio,iframe,canvas,[contenteditable]:not([contenteditable="false"]),[role="slider"],[aria-roledescription="carousel" i],.swiper,.swiper-container,.slick-slider,.carousel,.leaflet-container,.mapboxgl-map,[data-swipe-ignore]';
  let port, start, blocked = true;
  function reserved(target) {
    if (!target || target.closest(interactive)) return true;
    for (let node = target; node; node = node.parentElement) {
      const css = getComputedStyle(node);
      if (css.touchAction === 'none' || css.touchAction.includes('pan-y') ||
          node.scrollWidth > node.clientWidth + 4 && (/(auto|scroll)/.test(css.overflowX) || node === document.scrollingElement)) return true;
    }
    return false;
  }
  function zoomed() {
    return window.visualViewport && (visualViewport.scale > 1.04 || visualViewport.width + 5 < document.documentElement.clientWidth);
  }
  addEventListener('touchstart', e => {
    if (!e.isTrusted) return;
    if (e.touches.length === 1) {
      start = {url: location.href, x: scrollX, y: scrollY, time: performance.now(), event: e};
      blocked = document.fullscreenElement || document.hidden || zoomed() || !getSelection()?.isCollapsed;
    }
    if (!blocked) blocked = Array.from(e.touches).some(t => reserved(t.target));
  }, {capture: true, passive: true});
  addEventListener('touchmove', e => {
    if (!blocked && e.isTrusted) queueMicrotask(() => { if (e.defaultPrevented) blocked = true; });
  }, {passive: true});

  // GitHub moves repository tabs into More on narrow screens. Keep the site's order.
  function githubSection(step) {
    const data = document.querySelector('react-partial[partial-name="global-nav-bar"] > script[data-target="react-partial.embeddedData"]');
    if (!data || document.querySelector('[aria-modal="true"]')) return;
    let items;
    try { items = JSON.parse(data.textContent).props.contextRegion.localNavigation; } catch { return; }
    if (!Array.isArray(items)) return;
    const index = items.findIndex(item => item.href === location.pathname);
    if (index < 0) return;
    const next = items[index + step];
    if (!next) return;
    const link = document.createElement('a');
    link.href = next.href;
    if (link.origin !== location.origin || !link.pathname.startsWith(items[0].href + '/') && link.pathname !== items[0].href) return;
    location.assign(link.href);
    return 'changed';
  }
  function switchSection(step) {
    if (location.hostname === 'github.com') {
      const result = githubSection(step);
      if (result) return result;
    }
    const groups = new Map();
    for (const current of document.querySelectorAll(selected)) {
      const bar = current.closest(group);
      if (!bar || groups.has(bar) || bar.closest('footer,[role="dialog"],aside,[aria-hidden="true"]')) continue;
      const tabs = [...bar.querySelectorAll('a[href],[role="tab"]')].filter(el =>
        el.closest(group) === bar && el.getClientRects().length && !el.closest('[hidden],[aria-hidden="true"]') &&
        !el.parentElement.closest('[role="tab"]'));
      const active = tabs.filter(el => el.matches(selected) || el.parentElement.matches('li:is(.selected,.active,[aria-current="page"])'));
      if (active.length !== 1 || tabs.length < 2 || tabs.length > 24) continue;
      const index = tabs.indexOf(active[0]);
      const rect = active[0].getBoundingClientRect();
      const centers = tabs.map(el => el.getBoundingClientRect());
      if (!rect.width || centers.some(r => !r.width || Math.abs(r.top + r.height/2 - rect.top - rect.height/2) > 12)) continue;
      const next = tabs[index + (centers[0].left < centers[1].left ? step : -step)];
      groups.set(bar, {bar, next, top: rect.top, rank: bar.matches('[role="tablist"],.UnderlineNav-body,.nav-tabs') ? 1 : 0});
    }
    const choice = [...groups.values()].sort((a,b) => b.rank - a.rank || a.top - b.top)[0];
    if (!choice) return 'ignore';
    const el = choice.next;
    if (!el) {
      if (!matchMedia('(prefers-reduced-motion: reduce)').matches) {
        const bar = choice.bar;
        bar.animate([{translate:'0'}, {translate:(step * -8)+'px'}, {translate:'0'}], {duration:180});
      }
      return 'edge';
    }
    if (el.closest('[disabled],[aria-disabled="true"],[inert],[download],[aria-haspopup], [data-method],[data-turbo-method]') ||
        el.matches('button:not([type="button"])') && el.form || getComputedStyle(el).visibility !== 'visible') return 'ignore';
    if (el.matches('a')) {
      if (!el.href || el.origin !== location.origin || el.target && el.target !== '_self' ||
          !/^https?:$/.test(el.protocol) || /[/](logout|signout|delete|remove|unsubscribe)([/?#]|$)/i.test(el.href)) return 'ignore';
    } else if (!el.matches('[role="tab"]')) return 'ignore';
    el.click();
    return 'changed';
  }
  function connect() {
    if (port) return;
    const channel = browser.runtime.connectNative('jianGestures');
    port = channel;
    channel.onDisconnect.addListener(() => { if (port === channel) port = null; });
    channel.onMessage.addListener(msg => {
      if (!start || blocked || start.event.defaultPrevented || start.url !== location.href || msg.url !== location.href ||
          performance.now() - start.time > 1100 || document.hidden || zoomed() || Math.abs(scrollX-start.x)>4 || Math.abs(scrollY-start.y)>18) return;
      blocked = true;
      const result = msg.history ? 'history' : switchSection(msg.step);
      channel.postMessage({id: msg.id, result});
    });
  }
  addEventListener('pagehide', () => { port?.disconnect(); port = null; start = null; });
  addEventListener('pageshow', connect);
  connect();
})();
