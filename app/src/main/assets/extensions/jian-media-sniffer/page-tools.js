// Site-local cosmetic rules. Keep these independent of media collection.
const openJianMarker = (() => {
  if (window !== window.top) return;
  const key = 'hide:' + location.origin;
  const storage = browser.storage.local;
  const hidden = document.createElement('style');
  const dark = document.createElement('style');
  let rules = [], night = false, closePicker;
  function render(items) {
    rules = items || [];
    hidden.textContent = rules.map(selector => `${selector}{display:none!important}`).join('\n');
    if (document.documentElement && rules.length && !hidden.isConnected) document.documentElement.append(hidden);
  }
  function shade() {
    dark.remove();
    if (!night || !document.body) return;
    // Respect pages already rendered with a dark palette by Gecko.
    const bg = element => getComputedStyle(element).backgroundColor.match(/[\d.]+/g)?.map(Number);
    const body = bg(document.body), root = bg(document.documentElement);
    const color = body && body[3] !== 0 ? body : root;
    if (color && color[3] !== 0 && color[0]*.3 + color[1]*.59 + color[2]*.11 < 115) return;
    if (color?.[3] === 0 && getComputedStyle(document.documentElement).colorScheme.includes('dark')) return;
    dark.textContent = `html{filter:invert(.93) hue-rotate(180deg)!important;background:#fff!important}
      img,video,canvas,iframe,svg,[data-jian-picker]{filter:invert(1) hue-rotate(180deg)!important}`;
    document.documentElement.append(dark);
  }
  function updateNight(value) { night = value; requestAnimationFrame(shade); }
  browser.runtime.onMessage.addListener(message => {
    if (message.kind === 'sniffState' && night !== message.night) updateNight(message.night);
  });
  browser.storage.onChanged.addListener((changes, area) => {
    if (area === 'local' && changes[key]) render(changes[key].newValue);
  });
  function sync() {
    storage.get(key).then(data => render(data[key])).catch(() => {});
    browser.runtime.sendMessage({kind:'night'}).then(updateNight).catch(() => {});
  }
  sync();
  addEventListener('pageshow', sync);
  addEventListener('DOMContentLoaded', () => { render(rules); shade(); }, {once:true});
  addEventListener('pagehide', () => closePicker?.());

  function selectorFor(element) {
    const parts = [];
    for (let node = element; node && node !== document.body; node = node.parentElement) {
      if (node.id && node.id.length < 128) {
        const id = '#' + CSS.escape(node.id);
        if (document.querySelectorAll(id).length === 1) { parts.unshift(id); break; }
      }
      const name = CSS.escape(node.localName);
      const cls = Array.from(node.classList).slice(0,2).filter(c => c.length < 80).map(c => '.' + CSS.escape(c)).join('');
      if (cls && document.querySelectorAll(name + cls).length === 1) { parts.unshift(name + cls); break; }
      const n = Array.prototype.indexOf.call(node.parentElement.children, node) + 1;
      parts.unshift(`${name}${cls}:nth-child(${n})`);
    }
    const selector = parts.join(' > ');
    if (!selector || selector.length > 1024) return null;
    const matches = document.querySelectorAll(selector);
    return matches.length === 1 && matches[0] === element ? selector : null;
  }
  return function open() {
    if (!document.body) return false;
    closePicker?.();
    const host = document.createElement('div');
    host.dataset.jianPicker = '';
    host.style.cssText = 'all:initial!important;position:fixed!important;inset:0!important;z-index:2147483647!important;touch-action:none!important';
    const shadow = host.attachShadow({mode:'closed'});
    const box = document.createElement('div'), bar = document.createElement('div'), label = document.createElement('div');
    box.style.cssText = 'position:absolute;pointer-events:none;outline:3px solid #6483a5;background:#6483a533';
    bar.style.cssText = 'position:absolute;bottom:12px;left:3%;width:94%;background:white;color:#222;border-radius:16px;padding:10px;box-sizing:border-box;text-align:center;font:15px/26px sans-serif;box-shadow:0 3px 18px #0004';
    shadow.append(box,bar); bar.append(label);
    let selected;
    const close = closePicker = () => { host.remove(); closePicker = null; };
    function button(text, action) {
      const b = document.createElement('button'); b.textContent = text;
      b.style.cssText = 'border:none;border-radius:10px;font:15px sans-serif;padding:12px;margin:3px;background:#eee;color:#222';
      b.onclick = e => { if (e.isTrusted) action(); };
      bar.append(b); return b;
    }
    async function save(items) {
      try { await storage.set({[key]:items}); render(items); close(); }
      catch (_) { label.textContent = '保存失败，请重试'; }
    }
    button('取消', close);
    const undo = button('撤销上次', () => save(rules.slice(0,-1)));
    const parent = button('扩大', () => select(selected?.parentElement));
    const confirm = button('隐藏', () => {
      const selector = selected?.isConnected && selectorFor(selected);
      if (selector) save([...rules, selector]);
      else label.textContent = '请重新选择较小的区域';
    });
    confirm.style.background = '#6483a5'; confirm.style.color = 'white';
    function select(el) {
      if (!el || el === document.body || !document.body.contains(el)) el = null;
      selected = el;
      label.textContent = el ? '确认后在本站隐藏选中区域' : '点选广告区域 · 本站已隐藏 ' + rules.length + ' 项';
      confirm.hidden = !el; parent.hidden = !el || el.parentElement === document.body;
      undo.hidden = !rules.length || !!el;
      box.hidden = !el;
      if (!el) return;
      const r = el.getBoundingClientRect();
      Object.assign(box.style,{left:r.left+'px',top:r.top+'px',width:r.width+'px',height:r.height+'px'});
      const above = r.bottom > innerHeight - 130;
      bar.style.top = above ? '12px' : 'auto'; bar.style.bottom = above ? 'auto' : '12px';
    }
    shadow.addEventListener('click', e => e.stopPropagation());
    host.addEventListener('click', e => {
      if (!e.isTrusted) return;
      e.stopPropagation(); e.preventDefault();
      select(document.elementsFromPoint(e.clientX,e.clientY).find(el => el !== host));
    });
    select(null); document.documentElement.append(host); return true;
  };
})();
