(() => {
  "use strict";
  if (window !== top || !isSecureContext || location.protocol !== "https:") return;

  const visible = el => el?.isConnected && el.getRootNode() === document &&
    !el.matches(":disabled,[readonly]") && !el.closest("[hidden],[inert]") &&
    el.getClientRects().length && el.checkVisibility({opacityProperty:true, visibilityProperty:true});
  const username = el => ["text", "email", "tel"].includes(el.type) &&
    !hasHint(el, "one-time-code") && !/\bcc-/.test(el.autocomplete);
  const hasHint = (el, hint) => el.autocomplete.toLowerCase().split(/\s+/).includes(hint);

  function inspectLogin(field) {
    if (!(field instanceof HTMLInputElement) || !visible(field)) return;
    const form = field.form;
    const controls = form ? Array.from(form.elements) :
      Array.from(document.querySelectorAll("input")).filter(el => !el.form);
    const inputs = controls.filter(el => el instanceof HTMLInputElement);
    const passwords = inputs.filter(el => el.type === "password");
    const pass = passwords[0];
    if (passwords.length !== 1 || !visible(pass) || hasHint(pass, "new-password")) return;

    const names = inputs.filter(el => username(el) && visible(el) && inputs.indexOf(el) < inputs.indexOf(pass));
    const explicitNames = names.filter(el => hasHint(el, "username"));
    const user = explicitNames.length === 1 ? explicitNames[0] : names.length === 1 ? names[0] : null;
    if (!user || (field !== user && field !== pass)) return;
    const fields = {user, pass, form, userName: user.name, passName: pass.name, userType: user.type};
    if (!form) return fields;
    if (controls.some(el => el.hasAttribute("formaction") || el.hasAttribute("formmethod"))) return;

    const action = new URL(form.getAttribute("action") || location.href, document.baseURI);
    if (action.origin !== location.origin || action.username || action.password) return;
    if (form.method === "post") return {...fields, action: action.href, method: form.method};
    // A script-driven form can omit method and action if native GET cannot serialize credentials.
    if (form.method === "get" && !form.hasAttribute("method") && !form.hasAttribute("action") &&
        !user.name && !pass.name) return {...fields, action: action.href, method: form.method};
  }

  let port, prepared;
  const clear = () => { prepared = undefined; };
  function stillMatches(fields) {
    const current = inspectLogin(fields.user);
    return current && Object.keys(fields).every(key => fields[key] === current[key]);
  }
  function fill(input, value) {
    const setValue = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value").set;
    setValue.call(input, value);
    input.dispatchEvent(new Event("input", {bubbles: true, composed: true}));
  }
  function connect() {
    if (port) return;
    const connection = port = browser.runtime.connectNative("jianPasswordFill");
    connection.onDisconnect.addListener(() => {
      if (port !== connection) return;
      port = null;
      clear();
    });
    connection.onMessage.addListener(({id, url, phase, username, password}) => {
      if (url !== location.href || document.hidden || (phase !== "prepare" && phase !== "apply")) return;
      const reply = ok => connection.postMessage({id, url, phase, ok});
      try {
        if (phase === "prepare") {
          clear();
          const fields = inspectLogin(document.activeElement);
          if (fields) prepared = {id, fields, expires: performance.now() + 120_000};
          return reply(Boolean(prepared));
        }

        const target = prepared;
        clear();
        if (target?.id !== id || performance.now() > target.expires ||
            typeof username !== "string" || typeof password !== "string" || !stillMatches(target.fields)) {
          return reply(false);
        }
        const {user, pass} = target.fields;
        const focused = document.activeElement;
        if (focused && focused !== user && focused !== pass &&
            focused !== document.body && focused !== document.documentElement) return reply(false);
        fill(user, username);
        if (location.href !== url || document.hidden || user.value !== username || !stillMatches(target.fields)) {
          return reply(false);
        }
        fill(pass, password);
        return reply(pass.value === password);
      } catch (_) {
        return reply(false);
      }
    });
  }

  addEventListener("pagehide", clear);
  addEventListener("popstate", clear);
  addEventListener("hashchange", clear);
  addEventListener("submit", clear, true);
  document.addEventListener("input", event => {
    if (prepared && (event.target === prepared.fields.user || event.target === prepared.fields.pass)) clear();
  }, true);
  addEventListener("pageshow", connect);
  document.addEventListener("focusin", connect, true);
  document.addEventListener("pointerdown", event => {
    if (event.isTrusted && event.target instanceof HTMLInputElement) connect();
  }, true);
  connect();
})();
