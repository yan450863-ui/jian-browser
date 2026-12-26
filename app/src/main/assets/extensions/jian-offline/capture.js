// SPDX-License-Identifier: Apache-2.0
(() => {
  "use strict";
  let port;
  const MAX_HTML = 320000;
  const MAX_IMAGE = 120000;
  const MAX_IMAGES = 6;

  function inlineImage(image) {
    if (!image || !image.complete || image.naturalWidth < 32 || image.naturalHeight < 24) return "";
    const canvas = document.createElement("canvas");
    const scale = Math.min(1, 1000 / Math.max(image.naturalWidth, image.naturalHeight));
    canvas.width = Math.max(1, Math.round(image.naturalWidth * scale));
    canvas.height = Math.max(1, Math.round(image.naturalHeight * scale));
    try {
      const context = canvas.getContext("2d", {alpha: false});
      context.fillStyle = "#fff";
      context.fillRect(0, 0, canvas.width, canvas.height);
      context.drawImage(image, 0, 0, canvas.width, canvas.height);
      let data = canvas.toDataURL("image/jpeg", 0.74);
      // Keep detailed photos under the existing per-image budget instead of losing them entirely.
      if (data.length > MAX_IMAGE) {
        const shrink = Math.min(0.8, Math.sqrt(MAX_IMAGE / data.length) * 0.92);
        canvas.width = Math.max(1, Math.floor(canvas.width * shrink));
        canvas.height = Math.max(1, Math.floor(canvas.height * shrink));
        context.fillStyle = "#fff";
        context.fillRect(0, 0, canvas.width, canvas.height);
        context.drawImage(image, 0, 0, canvas.width, canvas.height);
        data = canvas.toDataURL("image/jpeg", 0.66);
      }
      return data.length <= MAX_IMAGE && data.startsWith("data:image/jpeg;base64,") ? data : "";
    } catch (_) {
      return "";
    }
  }

  function siteLinks(template) {
    const seen = new Set([location.href]);
    for (const current of template.content.querySelectorAll("a[href]")) {
      try { seen.add(new URL(current.getAttribute("href"), document.baseURI).href); } catch (_) {}
    }
    const links = [];
    const roots = [...document.querySelectorAll("main,article,[role=main],nav,aside")];
    if (!roots.length) roots.push(document.body);
    let inspected = 0;
    for (const root of roots) {
      for (const a of root.querySelectorAll("a[href]")) {
        if (++inspected > 1500 || links.length >= 100) return links;
        let url;
        try { url = new URL(a.href, document.baseURI); } catch (_) { continue; }
        const label = (a.textContent || a.getAttribute("aria-label") || "").trim().slice(0, 160);
        if (!label || url.origin !== location.origin || url.username || url.password ||
            !["http:", "https:"].includes(url.protocol) || url.href.length > 4096 || seen.has(url.href)) continue;
        seen.add(url.href);
        links.push({url: url.href, label});
      }
    }
    return links;
  }

  function capture(automatic) {
    if (document.contentType !== "text/html" || !document.body ||
        document.getElementsByTagName("*").length > 35000) return null;
    // Never automatically capture a page currently asking for passwords or payment details.
    if (automatic && document.querySelector("input[type=password],input[autocomplete=current-password],input[autocomplete=new-password],input[autocomplete=cc-number]")) return null;
    const copy = document.cloneNode(true);
    copy.querySelectorAll("form,input,textarea,select,button,iframe").forEach(node => node.remove());
    let article;
    try { article = new Readability(copy, {maxElemsToParse: 35000}).parse(); } catch (_) {}
    // A template stays inert. Only the live page's already loaded images are candidates.
    const template = document.createElement("template");
    if (article && article.length >= 80 && article.content.length <= MAX_HTML) {
      template.innerHTML = article.content;
    }
    // Short documentation indexes are useful too. Preserve an inert, bounded same-site
    // directory from the DOM that was actually visited; never request the linked pages.
    const links = siteLinks(template);
    if (!template.content.hasChildNodes() && links.length < 2) return null;
    if (links.length) {
      const section = document.createElement("section");
      const heading = document.createElement("h3");
      heading.textContent = "站内链接";
      const list = document.createElement("ul");
      for (const link of links) {
        const li = document.createElement("li"), anchor = document.createElement("a");
        anchor.href = link.url;
        anchor.textContent = link.label;
        li.append(anchor);
        list.append(li);
      }
      section.append(heading, list);
      template.content.append(section);
    }
    const loaded = new Map();
    for (const image of document.images) {
      if (image.complete && image.naturalWidth > 0) {
        if (image.currentSrc) loaded.set(image.currentSrc, image);
        if (image.src) loaded.set(image.src, image);
      }
      if (loaded.size > 800) break;
    }
    let imageCount = 0;
    let attempts = 0;
    for (const item of template.content.querySelectorAll("img")) {
      let url;
      try { url = new URL(item.getAttribute("src") || "", document.baseURI).href; } catch (_) {}
      const source = loaded.get(url);
      const data = source && imageCount < MAX_IMAGES && attempts++ < 18 ? inlineImage(source) : "";
      item.removeAttribute("srcset");
      if (data) {
        item.setAttribute("src", data);
        imageCount++;
      } else {
        const alt = (item.getAttribute("alt") || "").trim();
        item.replaceWith(document.createTextNode(alt));
      }
    }
    const html = template.innerHTML;
    if (html.length > 1400000) return null;
    return {title: (article?.title || document.title || "").slice(0, 300), html};
  }

  function connect() {
    if (port) return;
    const target = browser.runtime.connectNative("jianOffline");
    port = target;
    target.onDisconnect.addListener(() => { if (port === target) port = null; });
    target.onMessage.addListener(message => {
      if (!message || message.action !== "capture" || typeof message.id !== "string") return;
      const url = location.href;
      if (url !== message.url) {
        target.postMessage({id: message.id, url, ok: false});
        return;
      }
      let article;
      try { article = capture(message.automatic === true); } catch (_) {}
      target.postMessage(article ? {id: message.id, url, ok: true, ...article} : {id: message.id, url, ok: false});
    });
  }

  addEventListener("pagehide", () => { if (port) { port.disconnect(); port = null; } });
  addEventListener("pageshow", connect);
  connect();
})();
