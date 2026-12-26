const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");
const source = fs.readFileSync(path.join(__dirname, "../../app/src/main/assets/extensions/jian-offline/site.js"), "utf8");
// Mock only the DOM and Gecko native transport. Execute the actual viewer script.
function fixture(replyOverride) {
  const elements = new Map(), sent = [], navigated = [], listeners = [], callbacks = [], events = {};
  const text = value => ({nodeType:3,textContent:value});
  function node(name, attributes={}, children=[]) {
    return {
      nodeType:1, localName:name, attrs:attributes, childNodes:children, children, hidden:false,
      textContent:"", disabled:false, getAttribute(key){return this.attrs[key] || null;},
      append(...items){this.children.push(...items);}, replaceChildren(...children){this.children=children;},
      get childElementCount(){return this.children.filter(child => child.nodeType === 1).length;},
      setAttribute(key, value){this.attrs[key]=value;}, removeAttribute(key){delete this.attrs[key];},
      hasAttribute(key){return key in this.attrs;},
      addEventListener(name,fn){this[name]=fn;},
      querySelectorAll(){return [];},
    };
  }
  const pages = [{id:"1",title:"首页",url:"https://docs.test/",directory:"/"},
    {id:"2",title:"第二章",url:"https://docs.test/b",directory:"/chapters"}];
  const htmlChildren = [
    node("p", {onclick:"bad()"}, [text("正文")]),
    node("img", {src:"https://evil.test/leak"}),
    node("script",{},[text("bad()")]),
    node("a",{href:"jian-offline://page/Yg"},[text("下一章")]),
    node("a",{href:"javascript:bad()"},[text("恶意链接")]),
  ];
  const document = {
    getElementById(id){if(!elements.has(id)) elements.set(id,node(id)); return elements.get(id);},
    createElement(name){const el=node(name); if(name==="template") el.content={childNodes:htmlChildren}; return el;},
    createDocumentFragment(){return node("fragment");},createTextNode:text,
    documentElement:{scrollHeight:1000},title:"",
  };
  const location = {href:"moz-extension://mock/site.html?pack=1",protocol:"moz-extension:",host:"mock",pathname:"/site.html",
    assign(url){navigated.push(url);},reload(){}};
  const context = vm.createContext({
    document,location,Node:{TEXT_NODE:3,ELEMENT_NODE:1},URL,URLSearchParams,Date,Error,Map,Set,Promise,
    innerHeight:500,scrollY:0,scrollTo(){},requestAnimationFrame(fn){fn();},setTimeout,clearTimeout,
    confirm(){return true;},addEventListener(name,fn){events[name]=fn;},history:{back(){navigated.push("back")},forward(){navigated.push("forward")}},
    browser:{runtime:{connectNative(name){
      assert.equal(name,"jianOfflineSite");
      return {onMessage:{addListener(fn){listeners.push(fn)}},onDisconnect:{addListener(fn){callbacks.push(fn)}},
        postMessage(m){
          sent.push(m);
          const result = replyOverride?.(m) || (m.action==="read" ? {
            title:"测试网站",count:2,
            article:{...pages[0],position:0,revision:"123",saved:123,canUpdate:true,html:"fixture"},
          } : m.action==="follow" ? {local:"moz-extension://mock/site.html?pack=1&page=2"} : {updating:true});
          queueMicrotask(()=>listeners.forEach(fn=>fn({...result,id:m.id})));
        }};
    }}}
  });
  vm.runInContext(source,context);
  return {elements,sent,navigated,context,events,get:id=>elements.get(id)};
}
const flush=()=>new Promise(resolve=>setImmediate(resolve));
test("scroll end and early background save the latest position once per location",async()=>{
  const f=fixture(); await flush();
  f.context.scrollY=125;
  f.events.scroll();
  f.events.scrollend();
  f.context.scrollY=350;
  f.events.scroll();
  f.context.document.hidden=true;
  f.events.visibilitychange();
  f.events.pagehide();
  await flush();
  const writes=f.sent.filter(m=>m.action==="position");
  assert.deepEqual(writes.map(m=>[m.articleId,m.revision,m.position]),[["1","123",2500],["1","123",7000]]);
});
test("viewer renders saved content and rejects active or remote HTML",async()=>{
  const f=fixture(); await flush();
  assert.equal(f.get("site-title").textContent,"测试网站");
  assert.equal(f.get("count").textContent,"2 页");
  assert.equal(f.get("article").hidden,false);
  const output=f.get("content").children[0].children;
  assert.deepEqual(output.map(x=>x.localName),["p","a","a"]);
  assert.equal(output[0].attrs.onclick,undefined);
  assert.equal(output[2].href,undefined);
});
test("saved links navigate in the same tab; no page-owned mode or update buttons",async()=>{
  const f=fixture();await flush();
  const link=f.get("content").children[0].children[1];
  link.click({preventDefault(){}}); await flush();
  assert.ok(f.navigated[0].endsWith("page=2"));
  assert.ok(f.sent.some(m=>m.action==="follow"));
  assert.equal(f.get("update"),undefined);
  assert.equal(f.get("online"),undefined);
  assert.equal(f.get("directory"),undefined);
  assert.equal(f.get("history"),undefined);
});
test("local neighbours save position before switching and ignore non-local destinations",async()=>{
  const local="moz-extension://mock/site.html?pack=1&page=3";
  const f=fixture(m=>m.action==="read"?{
    title:"资料",count:3,index:2,article:{title:"第二页",html:"fixture",position:100,revision:"v2",saved:123},
    previous:{title:"外部",local:"https://docs.test/"},next:{title:"第三页",local}
  }:null);
  await flush();
  const nav=f.get("neighbours");
  assert.equal(f.get("count").textContent,"2 / 3 页");
  assert.equal(nav.childElementCount,1);
  assert.equal(nav.hidden,false);
  assert.equal(nav.children[0].children[1].textContent,"第三页");
  await nav.children[0].click({preventDefault(){}});
  assert.equal(f.sent.at(-1).action,"position");
  assert.deepEqual(f.navigated,[local]);
});
test("missing local page asks before opening original link in same tab",async()=>{
  const f=fixture(m=>m.action==="follow"?{online:"https://docs.test/b"}:null);await flush();
  const link=f.get("content").children[0].children[1];
  link.click({preventDefault(){}});await flush();
  assert.deepEqual(f.navigated,["https://docs.test/b"]);
});
test("a forged bridge destination cannot redirect the offline link",async()=>{
  const f=fixture(m=>m.action==="follow"?{local:"https://evil.test/"}:null);await flush();
  const link=f.get("content").children[0].children[1];
  link.click({preventDefault(){}});await flush();
  assert.deepEqual(f.navigated,[]);
});
