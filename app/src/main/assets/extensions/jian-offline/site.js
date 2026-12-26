// SPDX-License-Identifier: Apache-2.0
(() => {
  "use strict";
  const $ = id => document.getElementById(id);
  let port = null, next = 0, article = null, positionTimer = null, restoring = true;
  const pending = new Map();
  function connect() {
    if (port) return port;
    const p = browser.runtime.connectNative("jianOfflineSite");
    port = p;
    p.onMessage.addListener(msg => {
      const req = pending.get(msg?.id);
      if (!req) return;
      pending.delete(msg.id);
      clearTimeout(req.timer);
      msg.error ? req.reject(Error(msg.error)) : req.resolve(msg);
    });
    p.onDisconnect.addListener(() => {
      if (port === p) port = null;
      for (const req of pending.values()) { clearTimeout(req.timer); req.reject(Error("离线网站连接已断开")); }
      pending.clear();
    });
    return p;
  }
  function request(action, args = {}) {
    return new Promise((resolve, reject) => {
      const id = String(++next);
      const timer = setTimeout(() => { pending.delete(id); reject(Error("离线资料读取超时，请刷新重试")); }, 6000);
      pending.set(id, {resolve, reject, timer});
      try { connect().postMessage({id, action, ...args}); }
      catch (err) { clearTimeout(timer); pending.delete(id); reject(err); }
    });
  }
  function webUrl(raw) {
    try {
      const url = new URL(raw);
      return ["https:", "http:"].includes(url.protocol) && !url.username && !url.password ? url.href : null;
    } catch (_) { return null; }
  }
  function localUrl(raw) {
    try {
      const url = new URL(raw);
      return url.protocol === location.protocol && url.host === location.host && url.pathname === location.pathname ? url.href : null;
    } catch (_) { return null; }
  }
  function status(text) { $("status").hidden = !text; $("status").textContent = text || ""; }
  async function follow(raw) {
    try {
      await savePosition();
      const result = await request("follow", {link:raw});
      if (localUrl(result.local)) location.assign(result.local);
      else if (webUrl(result.online) && confirm("此网页尚未离线保存，联网打开原网页？")) location.assign(result.online);
    } catch (e) { status(e.message); }
  }
  // Reconstruct a strict inert DOM even if old stored HTML was malformed. No remote images/scripts/attributes.
  const tags = new Set("p div span section article h1 h2 h3 h4 h5 h6 br hr ul ol li dl dt dd blockquote pre code b strong em i s u sub sup figure figcaption img table thead tbody tr th td a".split(" "));
  function renderBody(html) {
    const template = document.createElement("template");
    template.innerHTML = html;
    function copy(node, parent) {
      if (node.nodeType === Node.TEXT_NODE) { parent.append(document.createTextNode(node.textContent)); return; }
      if (node.nodeType !== Node.ELEMENT_NODE || !tags.has(node.localName)) return;
      const el = document.createElement(node.localName);
      if (node.localName === "img") {
        const src = node.getAttribute("src") || "";
        if (!/^data:image\/jpeg;base64,[A-Za-z0-9+/]+={0,2}$/.test(src) || src.length > 120000) return;
        el.src = src; el.alt = node.getAttribute("alt") || "";
      }
      if (node.localName === "a") {
        const link = node.getAttribute("href") || "";
        if (/^jian-offline:\/\/page\/[A-Za-z0-9_-]+$/.test(link) && link.length <= 6000) {
          el.href = "#"; el.addEventListener("click", e => { e.preventDefault(); follow(link); });
        }
      }
      for (const child of node.childNodes) copy(child, el);
      parent.append(el);
    }
    const frag = document.createDocumentFragment();
    for (const node of template.content.childNodes) copy(node, frag);
    $("content").replaceChildren(frag);
  }
  let lastPosition = null, saving = null;
  function savePosition() {
    clearTimeout(positionTimer);
    if (!article || restoring) return;
    const max = document.documentElement.scrollHeight - innerHeight;
    if (max <= 0) return;
    const position = Math.max(0, Math.min(10000, Math.round(scrollY / max * 10000)));
    // scrollend, visibilitychange and pagehide can all describe the same scroll.
    if (position === lastPosition) return saving;
    lastPosition = position;
    const write = request("position", {articleId:article.id, revision:article.revision, position})
      .catch(() => { if (saving === write) lastPosition = null; });
    saving = write;
    return write;
  }
  function neighbours(result) {
    const nav = $("neighbours");
    for (const [key, label] of [["previous", "上一页"], ["next", "下一页"]]) {
      const target = result[key];
      const local = target && localUrl(target.local);
      if (!local) continue;
      const link = document.createElement("a");
      const text = document.createElement("strong");
      text.textContent = target.title || "离线网页";
      link.href = local;
      link.rel = key === "previous" ? "prev" : "next";
      link.append(label, text);
      link.addEventListener("click", async e => {
        e.preventDefault();
        if (nav.hasAttribute("aria-busy")) return;
        nav.setAttribute("aria-busy", "true");
        await savePosition();
        nav.removeAttribute("aria-busy");
        location.assign(local);
      });
      nav.append(link);
    }
    nav.hidden = !nav.childElementCount;
  }

  let progressFrame = 0;
  function updateProgress() {
    if (progressFrame || restoring || !article) return;
    progressFrame = requestAnimationFrame(() => {
      progressFrame = 0;
      const max = document.documentElement.scrollHeight - innerHeight;
      $("reading").hidden = max <= 0;
      $("reading").value = max <= 0 ? 0 : Math.round(scrollY * 1000 / max);
    });
  }

  async function read() {
    try {
      const result = await request("read");
      article = result.article || null;
      $("site-title").textContent = result.title;
      document.title = article ? article.title + " · 离线" : result.title + " · 离线";
      $("count").textContent = result.count ? (result.index ? result.index + " / " : "") + result.count + " 页" : "";
      if (!article) { status("这个离线网站还没有保存的网页。可点击高级功能键打开目录。"); return; }
      $("title").textContent = article.title;
      $("source").textContent = article.url;
      $("saved").textContent = "保存于 " + new Date(article.saved).toLocaleString();
      renderBody(article.html);
      neighbours(result);
      $("article").hidden = false;
      status("");
      // Let embedded local image dimensions settle before restoring the saved reading position.
      await Promise.all([...$("content").querySelectorAll("img")].map(img => img.decode().catch(()=>{})));
      const max = document.documentElement.scrollHeight - innerHeight;
      scrollTo(0, Math.max(0,max) * article.position / 10000);
      requestAnimationFrame(() => { restoring = false; updateProgress(); });
    } catch (e) { status(e.message); }
  }
  addEventListener("resize", updateProgress, {passive:true});
  addEventListener("scroll", () => {
    if (restoring) return;
    updateProgress();
    clearTimeout(positionTimer);
    positionTimer = setTimeout(savePosition, 250);
  }, {passive:true});
  addEventListener("scrollend", savePosition, {passive:true});
  addEventListener("visibilitychange", () => { if (document.hidden) savePosition(); });
  addEventListener("pagehide", savePosition);
  addEventListener("pageshow", e => { if (e.persisted) location.reload(); });
  read();
})();
