(() => {
  const root = document.querySelector('article, [role="article"], main, [role="main"]') || document.body;
  if (!root) return '';
  const unsafe = document.querySelector('input[type=password],input[autocomplete*=cc-],input[autocomplete=one-time-code],form textarea:focus,[contenteditable=true]:focus') ||
    Array.from(document.querySelectorAll('form input:not([type=hidden]):not([type=button]):not([type=submit]),textarea'))
      .some(el => el.value && !['checkbox','radio','search'].includes(el.type));
  if (unsafe) return '';
  const ignored = 'script,style,noscript,iframe,form,button,nav,footer,[hidden],[aria-hidden=true],[contenteditable=true],aside';
  const copy = root.cloneNode(true);
  copy.querySelectorAll(ignored).forEach(node => node.remove());
  copy.querySelectorAll('p,h1,h2,h3,h4,h5,blockquote,li,div,br,tr,pre').forEach(node => node.after('\n'));
  const text = copy.textContent.split('\n').map(line => line.replace(/\s+/g, ' ').trim()).filter(Boolean).join('\n\n').slice(0,160000);
  if (text.length < 12) return '';
  const links = [];
  const seen = new Set();
  for (const link of root.querySelectorAll('a[href]')) {
    if (links.length >= 40) break;
    if (link.closest(ignored) || !/^https?:$/.test(link.protocol) || link.origin !== location.origin || link.href.length>2048) continue;
    const url = link.href.split('#')[0];
    const title = link.innerText.trim().slice(0,120);
    if (!title || seen.has(url) || location.href.split('#')[0] === url) continue;
    seen.add(url);
    links.push({url, title});
  }
  const pictures = [];
  let used = 0;
  for (const img of location.protocol === 'resource:' ? [] : root.querySelectorAll('img')) {
    if (pictures.length >= 6 || used >= 450000) break;
    if (!img.complete || img.naturalWidth < 160 || img.naturalHeight < 90 || img.closest(ignored)) continue;
    try {
      const canvas = document.createElement('canvas');
      const ratio = Math.min(1, 780 / Math.max(img.naturalWidth,img.naturalHeight));
      canvas.width = Math.round(ratio*img.naturalWidth);
      canvas.height = Math.round(ratio*img.naturalHeight);
      canvas.getContext('2d').drawImage(img,0,0,canvas.width,canvas.height);
      let data = canvas.toDataURL('image/jpeg',0.72);
      if (used+data.length > 500000) {
        canvas.width = Math.max(1,Math.round(canvas.width*0.55));
        canvas.height = Math.max(1,Math.round(canvas.height*0.55));
        canvas.getContext('2d').drawImage(img,0,0,canvas.width,canvas.height);
        data = canvas.toDataURL('image/jpeg',0.62);
      }
      if (used+data.length <= 500000) {
        used += data.length;
        pictures.push(data);
      }
    } catch (_) { /* Cross-origin images remain on the website. */ }
  }
  return JSON.stringify({title:document.title.slice(0,180),url:location.href,text,links,pictures});
})()
