const assert = require('node:assert/strict');
const {randomUUID}=require('node:crypto');
const root='http://127.0.0.1:8182/api/v1/';
function client(){
 let cookie='';
 return async (path,body,status=200)=>{
  let res=await fetch(root+path,{headers:{cookie,'Content-Type':'application/json'},method:body?'POST':'GET',body:body?JSON.stringify(body):undefined});
  cookie=res.headers.get('set-cookie')?.split(';')[0]||cookie;
  let v=await res.json();
  assert.equal(res.status,status,path+' '+JSON.stringify(v).slice(0,200));
  return v;
 }
}
async function test(){
 const buyer=client(),seller=client(),mod=client(),guest=client();
 const demo=(c,id)=>c('auth',{mode:'demo',id});
 await demo(mod,'mod');
 for(const c of [buyer,seller])await c('auth',{mode:'register',name:'Тест',email:randomUUID()+'@example.com',password:randomUUID()});
 const listing=await guest('projects/demo1');
 assert.equal(listing.name,'SlotBot');
 assert(!('details' in listing||'contact' in listing));
 assert((await guest('projects?min=250000&max=250000&hours=4&stack=Kotlin')).items.some(p=>p.id==='demo1'));
 assert(!(await guest('projects?hours=168')).items.some(p=>p.id==='demo16'));
 assert(!(await guest('projects?hours=3')).items.some(p=>p.id==='demo1'));
 console.log('PASS public fields, boundaries and missing hours');
 await guest('contact',{id:'demo1'},401);
 await buyer('contact',{id:'demo1'},403);
 await buyer('approve',{id:'demo1'},403);
 const id=randomUUID();
 await buyer('order',{id});await buyer('order',{id});
 await Promise.all([buyer('simulate',{id,state:'paid'}),buyer('simulate',{id,state:'paid'})]);
 assert.equal((await buyer('account')).orders.length,1);
 const until=(await buyer('projects')).me.until;
 assert(Math.abs(until-Date.now()-30*86400000)<15000);
 assert((await buyer('contact',{id:'demo1'})).contact);
 console.log('PASS roles, duplicate order and simultaneous payment confirmations');
 await buyer('search',{title:'Тест',filters:{stack:'Kotlin'}});
 const doc={...listing,name:'Demo '+randomUUID(),price:80000,details:'Private'};
 const pid=(await seller('draft',{doc})).id;
 await seller('submit',{id:pid,doc,revision:1},422);
 const profile={name:'Мастер',bio:'',contact:'author@example.com',consent:true};
 await seller('profile',profile);
 await seller('submit',{id:pid,doc,revision:1});
 await guest('projects/'+pid,null,404);
 await mod('reject',{id:pid,revision:2,note:'Исправить'});
 assert.equal((await seller('account')).mine[0].reason,'Исправить');
 await seller('submit',{id:pid,doc,revision:3});
 await mod('approve',{id:pid,revision:2},409);
 await mod('approve',{id:pid,revision:4});
 assert((await buyer('account')).alerts.some(a=>a.pid===pid));
 assert.equal((await buyer('contact',{id:pid})).details,'Private');
 await seller('submit',{id:pid,doc:{...doc,price:200000},revision:5});
 assert.equal((await guest('projects/'+pid)).price,80000);
 await seller('profile',{...profile,consent:false});
 await buyer('contact',{id:pid},404);
 await seller('archive',{id:pid,note:'Продано'});
 await mod('approve',{id:pid,revision:6},409);
 await guest('projects/'+pid,null,404);
 console.log('PASS submission, rejection, revision, moderation, alerts, consent, archive');
 for(const p of ['demo1','demo2','demo3'])await buyer('view',{id:p});
 const rec=await buyer('projects?tab=personal&max=650000');
 assert(rec.items.length && rec.items.every(p=>p.why&&p.price<=650000&&!['demo1','demo2','demo3'].includes(p.id)));
 await buyer('clear',{});assert.equal((await buyer('projects')).history,0);
 await buyer('simulate',{id,state:'refunded'});
 await buyer('contact',{id:'demo1'},403);
 console.log('PASS recommendations, history and refund');
}
test().catch(e=>{console.error(e);process.exit(1)});
