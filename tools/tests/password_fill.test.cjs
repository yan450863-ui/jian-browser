const vm=require('node:vm'),fs=require('node:fs'),assert=require('node:assert/strict');
const script=fs.readFileSync('app/src/main/assets/extensions/jian-password-fill/fill.js','utf8');
function scenario(kind){
 const events={},sent=[],loc=new URL('https://fixture.invalid/login');
 const form={method:'post',getAttribute:()=>kind==='cross'?'https://other.invalid/':'/login'};
 class Input {
 constructor(type){Object.assign(this,{type,form,autocomplete:'',isConnected:true,value:'',name:type})}
 getRootNode(){return doc} matches(){return false} closest(){return null} getClientRects(){return [1]} checkVisibility(){return true}
 hasAttribute(){return false} dispatchEvent(){if(kind==='replace')form.elements[1]=new Input('password')}
 }
 const user=new Input('text'),pass=new Input('password');form.elements=[user,pass];
 const listen=(k,f)=>events[k]=f;
 const doc={addEventListener:listen,activeElement:user,baseURI:loc.href};
 const w={};let receive;
 const port={onDisconnect:{addListener(){}},onMessage:{addListener:f=>receive=f},postMessage:m=>sent.push(m)};
 vm.runInNewContext(script,{window:w,top:kind==='frame'?{}:w,document:doc,location:loc,isSecureContext:true,performance,crypto,HTMLInputElement:Input,Event,URL,addEventListener:listen,browser:{runtime:{connectNative:()=>port}}});
 events.click?.({isTrusted:kind!=='fake',button:0,target:user});
 const msg={id:'1',token:sent[0]?.token,url:loc.href};
 receive?.({...msg,phase:'prepare'});
 if(kind==='route')loc.pathname='/other';
 receive?.({...msg,phase:'apply',username:'fixture',password:'synthetic'});
 assert.equal(pass.value,kind==='ok'?'synthetic':'',kind);
}
for(const k of ['ok','fake','cross','frame','replace','route'])scenario(k);
console.log('6 cases passed')
