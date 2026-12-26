(() => {
  "use strict";
  if (window !== top || !isSecureContext || location.protocol !== "https:") return;
  let active, port;
  const visible = el => el?.isConnected && el.getRootNode() === document &&
    !el.matches(":disabled,[readonly]") && !el.closest("[hidden],[inert]") &&
    el.getClientRects().length && el.checkVisibility({opacityProperty:true,visibilityProperty:true});
  function inspect(user) {
    const form = user.form;
    if (!form || !visible(user) || !["text","email","tel"].includes(user.type) ||
        /one-time-code|new-password|cc-/.test(user.autocomplete)) return;
    const fields = Array.from(form.elements);
    const passwords = fields.filter(el => el instanceof HTMLInputElement && el.type === "password");
    const pass = passwords[0];
    if (passwords.length !== 1 || !visible(pass) || pass.autocomplete.includes("new-password") ||
        fields.indexOf(user) < 0 || fields.indexOf(user) >= fields.indexOf(pass)) return;
    const candidates = fields.filter(el => el instanceof HTMLInputElement &&
        ["text","email","tel"].includes(el.type) && visible(el));
    if (candidates.length !== 1 && !user.autocomplete.includes("username")) return;
    const action = new URL(form.getAttribute("action") || location.href, document.baseURI);
    if (action.origin !== location.origin || action.protocol !== "https:" || action.username || action.password ||
        form.method !== "post" || fields.some(el => el.hasAttribute("formaction") || el.hasAttribute("formmethod"))) return;
    return {user, pass, form, action:action.href, url:location.href, names:[user.name,pass.name].join("\n")};
  }
  function valid(a) {
    if (!a || a !== active || performance.now() - a.time > 60000) return false;
    const current = inspect(a.user);
    return current && ["pass","form","action","url","names"].every(k => current[k] === a[k]);
  }
  function clear() { active = undefined; }
  addEventListener("pagehide", clear);
  addEventListener("popstate", clear);
  addEventListener("hashchange", clear);
  addEventListener("submit", clear, true);
  document.addEventListener("focusin", e => { if (active && e.target !== active.user) clear(); }, true);
  document.addEventListener("click", e => {
    clear();
    if (!e.isTrusted || e.button !== 0 || !(e.target instanceof HTMLInputElement) ||
        document.activeElement !== e.target || document.hidden) return;
    const fields = inspect(e.target);
    if (!fields) return;
    const a = active = {...fields, token:crypto.randomUUID(), time:performance.now()};
    if (!port) {
      const p = port = browser.runtime.connectNative("jianPasswordFill");
      p.onDisconnect.addListener(() => { clear(); port = null; });
      p.onMessage.addListener(m => {
        const state = active;
        if (!state || m.token !== state.token || m.url !== location.href || !valid(state)) return;
        const reply = phase => p.postMessage({phase,id:m.id,url:location.href,ok:true});
        if (m.phase === "prepare") {
          state.id = m.id;
          reply("prepared");
        } else if (m.phase === "apply" && state.id && state.id === m.id && !document.hidden) {
          state.user.value = m.username;
          state.user.dispatchEvent(new Event("input",{bubbles:true}));
          if (!valid(state) || state.user.value !== m.username) return;
          clear();
          state.pass.value = m.password;
          state.pass.dispatchEvent(new Event("input",{bubbles:true}));
          reply("applied");
        }
      });
    }
    const rect = e.target.getBoundingClientRect();
    const view = window.visualViewport;
    const dx = view?.offsetLeft || 0, dy = view?.offsetTop || 0;
    port.postMessage({phase:"choose",token:a.token,url:a.url,
      x:rect.left-dx,y:rect.top-dy,bottom:rect.bottom-dy,
      scale:(window.devicePixelRatio || 1)*(view?.scale || 1)});
  },true);
})();
