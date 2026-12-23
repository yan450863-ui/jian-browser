// SPDX-License-Identifier: Apache-2.0
// Ordinary anchor links may use the current tab. Never flatten native window.open:
// a website may need its opener, POST, postMessage or window.close for authentication.
(() => {
  const web = url => url && (url.protocol === 'http:' || url.protocol === 'https:');
  const loginSegments = new Set(['login','log-in','log_in','signin','sign-in','sign_in',
    'signup','sign-up','sign_up','register','registration','登录','注册']);
  const authSegments = new Set(['authorize','authorization','oauth','oauth2','oidc','saml','sso','authenticate']);
  const protocolKeys = new Set(['client_id','redirect_uri','response_type','code_challenge',
    'state','samlrequest','samlresponse','relaystate','oauth_token','id_token_hint']);
  function segments(url) {
    return url.pathname.toLowerCase().split('/').map(value => {
      try { return decodeURIComponent(value).toLowerCase(); } catch (_) { return value; }
    });
  }
  function hasProtocolParameters(url) {
    return [...url.searchParams.keys()].some(key => protocolKeys.has(key.toLowerCase()));
  }
  // Return only a target change; the browser still performs its original navigation.
  function targetFor({source, href, target = '', ordinaryCurrent = true, download = false, topLevel = true}) {
    if (download || !topLevel) return null;
    let from, to;
    try { from = new URL(source); to = new URL(href, from); } catch (_) { return null; }
    if (!web(from) || !web(to) || to.username || to.password) return null;
    const t = target.toLowerCase();
    if (t && t !== '_self' && t !== '_blank') return null; // named frames/windows stay intact
    const path = segments(to);
    const login = path.some(value => loginSegments.has(value));
    const protocol = path.some(value => authSegments.has(value)) || hasProtocolParameters(to);
    // A plain HTTPS login/register link to a different host can safely offer a new tab.
    // Full-page OAuth/SAML flows can depend on the current tab's state; don't force them
    // into a new browsing context. An explicit native authorization window is preserved.
    if (login || protocol) {
      if (t === '_blank') return null;
      if (login && !protocol && to.protocol === 'https:' && to.hostname !== from.hostname) return '_blank';
      return null;
    }
    return ordinaryCurrent && t === '_blank' ? '_self' : null;
  }

  if (typeof module === 'object' && module.exports) {
    module.exports = {targetFor};
    return;
  }

  let ordinaryCurrent = true;
  browser.runtime.sendMessage({kind:'guardVideo'}).then(value => { ordinaryCurrent = value !== false; }).catch(() => {});
  browser.runtime.onMessage.addListener(message => {
    if (message?.kind === 'sniffState') ordinaryCurrent = message.guardVideo !== false;
  });

  window.addEventListener('click', event => {
    if (!event.isTrusted || event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
    const link = event.composedPath().find(el => el instanceof HTMLAnchorElement || el instanceof HTMLAreaElement);
    if (!link?.hasAttribute('href')) return;
    const previous = link.getAttribute('target');
    const target = previous ?? document.querySelector('base[target]')?.getAttribute('target') ?? '';
    const next = targetFor({
      source: location.href, href: link.href, target, ordinaryCurrent,
      download: link.hasAttribute('download'), topLevel: window === window.top,
    });
    if (!next || next === target) return;
    link.setAttribute('target', next);
    // The default action runs after click dispatch. Restore only our own mutation,
    // never overwrite a site's subsequent change or force a canceled click to navigate.
    setTimeout(() => {
      if (link.getAttribute('target') !== next) return;
      if (previous === null) link.removeAttribute('target'); else link.setAttribute('target', previous);
    }, 0);
  }, true);
})();
