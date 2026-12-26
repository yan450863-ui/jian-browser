const vm=require('node:vm'),fs=require('node:fs'),assert=require('node:assert/strict');
const script=fs.readFileSync('app/src/main/assets/extensions/jian-password-fill/fill.js','utf8');
function scenario(kind){
 const events={},sent=[],loc=new URL('https://fixture.invalid/login');
 const form={method:kind==='get'?'get':'post',getAttribute:()=>kind==='cross'?'https://other.invalid/':kind==='implicit'?null:'/login'};
 class Input {
 constructor(type){Object.assign(this,{type,form,autocomplete:'',isConnected:true,value:'',name:type})}
 getRootNode(){return doc} matches(){return false} closest(){return null} getClientRects(){return [1]} getBoundingClientRect(){return {left:10,top:20,bottom:40}} checkVisibility(){return true}
 hasAttribute(){return false} dispatchEvent(){if(kind==='replace')form.elements[1]=new Input('password')}
 }
 const user=new Input('text'),pass=new Input('password');form.elements=[user,pass];
 if(kind==='register')pass.autocomplete='new-password';
 const listen=(k,f)=>events[k]=f;
 const doc={addEventListener:listen,activeElement:user,baseURI:loc.href};
 const w=kind==='zoom'?{devicePixelRatio:3,visualViewport:{offsetLeft:4,offsetTop:7,scale:2}}:{};let receive;
 const port={onDisconnect:{addListener(){}},onMessage:{addListener:f=>receive=f},postMessage:m=>sent.push(m)};
 vm.runInNewContext(script,{window:w,top:kind==='frame'?{}:w,document:doc,location:loc,isSecureContext:true,performance,crypto,HTMLInputElement:Input,Event,URL,addEventListener:listen,browser:{runtime:{connectNative:()=>port}}});
 events.click?.({isTrusted:kind!=='fake',button:0,target:user});
 if(kind==='zoom'){
   const {x,y,bottom,scale}=sent[0];
   assert.deepEqual([x,y,bottom,scale],[6,13,33,6]);
 }
 if(['get','cross','frame','fake','register'].includes(kind))assert.equal(sent.length,0,kind);
 const msg={id:'1',token:sent[0]?.token,url:loc.href};
 receive?.({...msg,phase:'prepare'});
 if(kind==='route')loc.pathname='/other';
 if(kind==='changed')form.getAttribute=()=>'https://other.invalid/';
 if(kind==='stale')events.click({isTrusted:true,button:0,target:user});
 if(kind==='hidden')doc.hidden=true;
 receive?.({...msg,phase:'apply',username:'fixture',password:'synthetic'});
 const fills=['ok','implicit','zoom'].includes(kind);
 assert.equal(pass.value,fills?'synthetic':'',kind);
 assert.equal(sent.some(m=>m.phase==='applied'),fills,kind);
 if(fills)assert.equal(user.value,'fixture');
}
const cases=['ok','implicit','zoom','fake','cross','get','register','frame','replace','route','changed','stale','hidden'];
for(const k of cases)scenario(k);
console.log(cases.length+' cases passed');
