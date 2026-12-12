let data={items:[],favorites:[],stack:[]}, filters={}, tab='catalog', account={}, searchTimer, notifyTimer, resume, orderId, requestNo=0;
const dialog=$('dialog');
const active=()=>data.me?.until>Date.now();
const formData=form=>Object.fromEntries(new FormData(form));
async function api(path,body) {
 const response=await fetch('/api/v1/'+path,body?{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body),cache:'no-store'}:{cache:'no-store'});
 const value=await response.json();
 if(!response.ok) throw Error(value.message||'Не удалось выполнить действие');
 return value;
}
function toast(text){
 const t=$('.toast');
 clearTimeout(notifyTimer); t.textContent=text; t.hidden=false;
 (dialog.open?dialog:document.body).append(t);
 notifyTimer=setTimeout(()=>t.hidden=true,2800);
}
function close(){if($('.toast'))document.body.append($('.toast'));dialog.close();dialog.innerHTML='';resume=null}
function show(title,html,back=''){
 if($('.toast')){ $('.toast').hidden=true;document.body.append($('.toast')) }
 dialog.innerHTML=`<div class="row spread dialogHead">${back?ib(back,'ArrowLeft','Назад'):''}<h2>${title}</h2>${ib('close','X','Закрыть')}</div><div class="content">${html}<p class="error" role="alert"></p></div>`;
 if(!dialog.open)dialog.showModal();
 dialog.scrollTop=0;
}
function error(e){
 const message=e.message==='Failed to fetch'?'Нет соединения. Повторите попытку.':e.message;
 if(dialog.open && $('.error')){$('.error').textContent=message; $('.error').scrollIntoView({block:'nearest'})}
 else toast(message);
}
async function load(partial=false){
 const no=++requestNo;
 const fresh=await api('projects?'+new URLSearchParams({...filters,tab:tab==='saved'?'saved':filters.tab||''}));
 if(no!==requestNo)return;
 data=fresh;
 if(partial && $('#results')) {$('#results').innerHTML=results();return}
 const previousOffset=$('.chips')?.scrollLeft||0;
 $('header').innerHTML=header();
 $('main').innerHTML=tab==='profile'?profile():catalog();
 const chips=$('.chips');
 if(chips){
  chips.scrollLeft=previousOffset;
  const activeChip=chips.querySelector('.selected');
  if(activeChip){
   const bounds=activeChip.getBoundingClientRect();
   const parent=chips.getBoundingClientRect();
   if(bounds.left<parent.left||bounds.right>parent.right)
    chips.scrollLeft+=bounds.left-parent.left-18;
  }
 }
}
async function go(next) {
 close();tab=next;filters={};window.scrollTo(0,0);await load();
}
function guard(fn){
 if(data.me)return fn();
 resume=fn;login();
}
const menu=(key,label,i,id='')=>btn(key,icon(i)+h(label)+icon('ChevronRight',17),'menu',id);
function login(register=false){
 show(register?'Новый профиль':'Войти в Micrup',`
 <form id="login" data-mode="${register?'register':'login'}">
 ${register?field('Имя','name','','required maxlength="60"'):''}
 ${field('Почта','email','','required autocomplete="email"','email')}
 ${field('Пароль','password','','required minlength="8" maxlength="128" placeholder="От 8 символов"','password')}
 ${submit(register?'Создать профиль':'Войти')}</form>
 ${btn(register?'login':'register',register?'Уже есть профиль':'Зарегистрироваться','text')}
 <div class="soft"><strong>Демо-вход</strong>${menu('demo','Покупатель','UserRound','buyer')}${menu('demo','Продавец','Store','seller')}${menu('demo','Модератор','ShieldCheck','mod')}</div>`)
}
async function authenticate(values){
 await api('auth',values);
 const next=resume;close();orderId=null;account={};await load();if(next)await next();
}
function profile(){
 const m=data.me;
 return `<section class="stack"><div class="title"><h1>Профиль</h1></div>
 ${m?`<div class="box row spread"><div><h3>${h(m.name)}</h3><span class="muted">${h(m.bio)}</span></div>${ib('editProfile','Pencil','Изменить профиль')}</div>
 <div class="box">${menu('mine','Мои проекты','FolderOpen')}${menu('documents','Мои документы','FileText')}${m.id==='mod'?menu('queue','Модерация','ShieldCheck'):''}${menu('billing',active()?'Подписка до '+date(m.until):'Подписка','CreditCard')}${menu('alerts','Сохранённые поиски','Bell')}${menu('history','История оплат','History')}</div>`:`<div class="box stack"><p>Войдите, чтобы сохранять проекты и размещать свои объявления.</p>${btn('login','Войти или зарегистрироваться','primary')}</div>`}
 <div class="box">${menu('guides','Как передать проект','BookOpen')}${m?menu('logout','Выйти','LogOut'):''}</div></section>`
}
function editProfile(){
 const m=data.me;
 show('Настройки профиля',`<form id="profile">${field('Имя','name',m.name,'required maxlength="60"')}${area('О себе','bio',m.bio,'maxlength="240"')}
 ${field('Почта или @имя в Telegram','contact',m.contact)}
 <label class="choice"><input name="consent" type="checkbox" ${m.consent?'checked':''}>Показывать контакт подписчикам</label>
 ${submit('Сохранить')}</form>`)
}
function filterDialog(){
 show('Фильтры',`<form id="filters">
 <div class="pair">${num('Цена от, ₽','min',filters.min)}${num('Цена до, ₽','max',filters.max)}</div>
 ${num('Выручка за месяц от, ₽','revenue',filters.revenue)}
 ${num('Поддержка до, ч в неделю','hours',filters.hours,'max="168"')}
 <div><strong>Технологии</strong><br><small>Подойдёт любая из выбранных</small></div>
 <div class="pair">${data.stack.map(t=>`<label class="choice"><input type="checkbox" name="tech" value="${h(t)}" ${(filters.stack||'').split(',').includes(t)?'checked':''}>${h(t)}</label>`).join('')}</div>
 ${submit('Применить')}<div class="row spread">${btn('reset','Сбросить','text')}${btn('saveSearch',icon('BellPlus',17)+'Сохранить поиск','text')}</div></form>`)
}
const num=(title,key,value,attr='')=>field(title,key,value,'min="0" inputmode="numeric" '+attr,'number');
function readFilters(){
 const form=$('#filters');
 if(!form.reportValidity())return false;
 const values=formData(form);delete values.tech;
 values.stack=new FormData(form).getAll('tech').join(',');
 if(values.min && values.max && +values.min>+values.max)throw Error('Минимальная цена больше максимальной');
 Object.assign(filters,values);return true;
}
let current;
function details(p,actions=''){
 const metric=(name,v)=>`<div><small>${name}</small><strong>${h(v)}</strong></div>`;
 return `<div class="row spread">${stamp(p)}${p.id?bookmark(p.id):''}</div><p class="copy">${h(p.description)}</p>${tags(p)}
 <div class="pair metricBox">
 ${metric('Цена проекта',money(p.price))}${metric('Поддержка',p.hours==null?'Нет данных':p.hours+' ч/нед.')}
 ${metric('Выручка',money(p.revenue))}${metric('Расходы',money(p.cost))}
 ${metric('Платящие клиенты',p.clients)}${metric('Отчётный месяц',p.month)}
 </div><small>Данные со слов автора</small>
 ${actions}
 ${p.image?`<img class="shot" alt="Скриншот проекта" src="${h(p.image)}">`:''}
 ${p.proof?`<small>Только для проверки показателей</small><img class="shot" alt="Подтверждение показателей" src="${h(p.proof)}">`:''}
 ${[['Обслуживание',p.support],['Что передаётся',p.assets],['Причина продажи',p.reason]].map(([k,v])=>`<div><strong>${k}</strong><p class="copy">${h(v)}</p></div>`).join('')}`;
}
async function openProject(id,view=true){
 current=await api('projects/'+id);
 if(data.me && view)await api('view',{id});
 const actions=btn('seller',icon('UserRound')+h(current.seller)+icon('ChevronRight'),'wide outline')+
 btn('reveal',current.hasContact?'Показать контакты':'Контакты недоступны','wide primary','',current.hasContact?'':'disabled')+
 (data.me?.id===current.owner?'':btn('contract',icon('FileText',18)+'Подготовить договор','wide outline',current.id))+
 paymentAction(current);
 show('О проекте',`${details(current,actions)}
 <div class="row spread">${btn('guides','Как передать проект','text')}${btn('report','Пожаловаться','text')}</div>`)
}
function paymentAction(p){
 if(data.me?.id===p.owner)return '';
 return btn('recordPayment','Я уже оплатил проект','text paymentAction',p.id);
}
function contractPath(id){return 'projects/'+encodeURIComponent(id)+'/contract'}
async function contractForm(id){
 const project=current;
 const draft=await api(contractPath(id));
 if(current!==project || project.id!==id)return;
 const required=new Set(['seller_name','buyer_name','project_name','price']);
 const inputs=draft.fields.map(f=>{
  const attrs=`maxlength="${f.max}" ${required.has(f.key)?'required':''}`;
  if(f.type==='textarea')return area(h(f.label),f.key,f.value,attrs);
  if(f.type==='number')return field(h(f.label),f.key,f.value,`${attrs} min="1" max="${10**f.max-1}" step="1" inputmode="numeric"`,'number');
  return field(h(f.label),f.key,f.value,attrs,f.type);
 }).join('');
 show('Договор об отчуждении права',`<p class="copy">Проверьте данные для договора по проекту ${h(project.name)}.</p>
 <form id="contract" data-id="${h(id)}" data-published-at="${draft.publishedAt}" autocomplete="off">
 ${inputs}${submit('Сформировать DOCX')}</form>`,'backProject');
}
async function createContract(form,fields){
 const doc=await api(contractPath(form.dataset.id),{publishedAt:Number(form.dataset.publishedAt),fields});
 if(!form.isConnected)return;
 show('Договор готов',`<p class="copy">${h(current.name)} · DOCX без подписей</p>
 <a class="button primary wide" download="Micrup-contract.docx" href="/api/v1/contracts/${encodeURIComponent(doc.id)}/file.docx">${icon('Download',18)} Скачать DOCX</a>`, 'backProject');
}
function downloadDocument(doc){
 return `<a class="button primary wide pdfLink" download="Micrup-${h(doc.id)}.pdf" href="/api/v1/documents/${encodeURIComponent(doc.id)}/file.pdf">${icon('Download',18)} Скачать PDF</a>`;
}
async function recordPayment(id){
 const project=current;
 if(!project || project.id!==id)throw Error('Откройте карточку проекта заново');
 const doc=await api('projects/'+encodeURIComponent(id)+'/documents',{publishedAt:project.publishedAt});
 if(current?.id!==id || !data.me)return;
 show('Документ готов',`<div class="paperSummary">
 <span class="paperIcon">${icon('FileText',30)}</span>
 <h3>Отметка об оплате</h3><p>${h(doc.title)} · ${date(doc.created)}</p>
 <small>Цена в объявлении · ${money(doc.price)}</small></div>
 <p class="copy">Вы отметили полную оплату проекта. Micrup не проверяет перевод. Это личная запись покупателя, а не банковская квитанция.</p>
 ${downloadDocument(doc)}
 <p class="copy">PDF сохранён в разделе «Профиль → Мои документы».</p>`,'backProject');
}
async function documents(){
 const docs=await api('documents');
 show('Мои документы',docs.length?docs.map(d=>`<div class="soft">
 <h3>${h(d.title)}</h3><p class="copy">Отметка об оплате · ${date(d.created)}</p>
 <small>Цена в объявлении · ${money(d.price)}</small>${downloadDocument(d)}</div>`).join(''):
 '<p class="copy">В карточке купленного проекта нажмите «Я уже оплатил проект». Здесь появится ваша отметка об оплате в PDF.</p>');
}
async function seller(){
 const p=current, others=(await api('projects')).items.filter(x=>x.owner===p.owner&&x.id!==p.id);
 show('Продавец',`<h3>${h(p.seller)}</h3><p class="copy">${h(p.bio)}</p>
 ${p.hasContact?btn('reveal','Показать контакты','primary'):'Контакты недоступны'}
 ${others.length?`<strong>Другие проекты</strong><div>${others.map(x=>menu('open',x.name,'Layers',x.id)).join('')}</div>`:''}`,'backProject')
}
async function reveal(){
 const p=await api('projects/'+current.id);
 if(!p.hasContact)throw Error('Контакт недоступен');
 if(!active() && data.me.id!==p.owner)return billing(true);
 const info=await api('contact',{id:p.id});
 const link=info.contact.startsWith('@')?'https://t.me/'+encodeURIComponent(info.contact.slice(1)):'mailto:'+encodeURIComponent(info.contact);
 show('Контакты',`<strong>${h(p.seller)}</strong><div class="soft row spread"><span id="contact">${h(info.contact)}</span>${ib('copy','Copy','Скопировать')}</div>
 <a class="button" rel="noopener noreferrer" href="${link}">Открыть ${info.contact.startsWith('@')?'Telegram':'почту'} ${icon('ExternalLink',16)}</a>
 <p class="copy">${h(info.details)}</p><small>Общение и расчёты проходят вне Micrup.</small>`,'backProject')
 const contact=$('#contact');
 if(data.me.id!==p.owner && data.me.until-Date.now()<2147483647)setTimeout(()=>{if(contact.isConnected)close()},Math.max(0,data.me.until-Date.now()));
}
document.addEventListener('visibilitychange',()=>{if(document.hidden&&$('#contact'))close()});
let afterPay;
function billing(forContact=false,callback=null){
 afterPay=forContact?reveal:callback;
 show('Подписка Micrup',`<h3>990 ₽ за 30 дней</h3><p class="copy">Контакты продавцов, дополнительные сведения и уведомления о новых проектах по сохранённым поискам.</p>
 ${active()?`<strong>Активна до ${date(data.me.until)}</strong>`:''}
 <div class="soft">Тестовый режим. Деньги не списываются. Продление вручную.</div>
 ${btn('pay',active()?'Продлить на 30 дней':'Оформить подписку','primary')}`,forContact?'backProject':'')
}
async function pay(){
 orderId ||= crypto.randomUUID();
 await api('order',{id:orderId});
 show('Тестовая оплата',`<p>Доступ на 30 дней · 990 ₽</p><p class="copy">Без списания денег</p>${btn('paid','Подтвердить оплату','primary',orderId)}${btn('cancelled','Отменить','outline',orderId)}`)
}
async function simulate(state,id){
 await api('simulate',{id,state});orderId=null;close();await load();
 if(state==='paid'&&afterPay){const next=afterPay;afterPay=null;await next()}
 else toast({paid:'Подписка активна',cancelled:'Оплата отменена',refunded:'Тестовый возврат оформлен'}[state])
}

let editing, step;
const localKey=()=> 'micrup.draft.'+data.me.id+'.'+(editing.id||'new');
const steps=['Описание','Показатели','Поддержка','Передача','Предпросмотр'];
function edit(id){
 editing=account.mine?.find(p=>p.id===id)||{id:'',revision:0,doc:{type:types[0]}};
 const stored=JSON.parse(localStorage.getItem(localKey())||'null');
 if(stored && stored.revision===editing.revision)editing=stored;
 step=0;wizard();
}
function persist(){
 const form=$('#editor');
 if(form){
  Object.assign(editing.doc,formData(form));
  try {localStorage.setItem(localKey(),JSON.stringify(editing))}
  catch {toast('Память устройства заполнена. Сохраните черновик на сервере.')}
 }
}
function upload(key,title){
 const src=editing.doc[key];
 return `<label class="field">${title}<input type="file" data-upload="${key}" accept="image/png,image/jpeg,image/webp"></label>${src?`<img class="shot" src="${h(src)}" alt="Предпросмотр">${btn('removeUpload','Убрать снимок','text',key)}`:''}`
}
async function resizeImage(input){
 const file=input.files[0];if(!file)return;
 if(file.size>10000000 || !['image/png','image/jpeg','image/webp'].includes(file.type))throw Error('Выберите PNG, JPEG или WebP до 10 МБ');
 const bitmap=await createImageBitmap(file);
 const scale=Math.min(1,1100/Math.max(bitmap.width,bitmap.height));
 const canvas=document.createElement('canvas');
 canvas.width=Math.max(1,Math.round(bitmap.width*scale));canvas.height=Math.max(1,Math.round(bitmap.height*scale));
 const ctx=canvas.getContext('2d');ctx.fillStyle='#fff';ctx.fillRect(0,0,canvas.width,canvas.height);
 ctx.drawImage(bitmap,0,0,canvas.width,canvas.height);bitmap.close();
 const jpg=canvas.toDataURL('image/jpeg',.78);
 if(jpg.length>640000)throw Error('Снимок слишком большой. Попробуйте обрезать его.');
 if(input.isConnected && dialog.open){editing.doc[input.dataset.upload]=jpg;persist();wizard()}
}
function wizard(){
 const p=editing.doc;
 let body;
 if(step===0)body=field('Название','name',p.name,'required maxlength="48"')+
 `<label class="field">Тип проекта<select name="type">${types.map(t=>`<option ${t===p.type?'selected':''}>${t}</option>`).join('')}</select></label>`+
 area('Краткое описание','description',p.description,'required maxlength="250"')+
 num('Цена, ₽','price',p.price,'required')+upload('image','Скриншот проекта · необязательно');
 if(step===1)body=field('Завершённый месяц','month',p.month,'required','month')+num('Выручка, ₽','revenue',p.revenue,'required')+num('Расходы, ₽ · можно пропустить','cost',p.cost)+num('Платящие клиенты','clients',p.clients,'required');
 if(step===1)body+=upload('proof','Обезличенный снимок для модератора · необязательно');
 if(step===2)body=field('Технологии через запятую','stack',p.stack,'required maxlength="120" placeholder="Kotlin, PostgreSQL"')+
 num('Часов в неделю · можно пропустить','hours',p.hours,'max="168"')+
 area('Что нужно делать и от кого зависит проект','support',p.support,'required maxlength="800"');
 if(step===3)body=area('Что входит в передачу','assets',p.assets,'required maxlength="800"')+
 area('Причина продажи','reason',p.reason,'required maxlength="800"')+area('Дополнительно для подписчиков','details',p.details,'maxlength="800"');
 if(step===4)body=details({...p,hours:p.hours||null,cost:p.cost||null,color:'teal',icon:'custom'})+
 (data.me.consent?`<small>Контакт для подписчиков · ${h(data.me.contact)}</small>`:`<p>Перед публикацией укажите контакт в профиле. Данные уже сохранены на устройстве.</p>${btn('contactSettings','Настроить профиль')}`);
 show(steps[step],`<small>Шаг ${step+1} из 5</small><form id="editor">${body}${submit(step===4?'Отправить на модерацию':'Далее')}${btn('draft','Сохранить черновик','text')}</form>`,step?'prev':'');
}
async function sendDoc(mode){
 persist();
 await api(mode,editing);
 localStorage.removeItem(localKey());
 close();await panel('mine');
}
const states={published:'Опубликовано',draft:'Черновик',review:'На проверке',rejected:'На доработке',archive:'В архиве'};
const statuses={pending:'Ожидает оплаты',paid:'Оплачено',cancelled:'Отменено',refunded:'Возврат'};
async function panel(key){
 account=await api('account');
 if(key==='mine')show('Мои проекты',`${btn('create',icon('Plus')+'Разместить проект','primary')}
 ${account.mine.map(p=>`<div class="box stack"><h3>${h(p.doc.name||'Без названия')}</h3><span>${states[p.state]} · ${h(p.reason)}</span><div class="row spread">${btn('edit','Изменить','outline',p.id)}${p.state==='archive'?'':btn('archive','Снять с публикации','text',p.id)}</div></div>`).join('')||'<p>У вас пока нет проектов</p>'}`);
 if(key==='queue')show('Модерация',account.queue.map(p=>menu('review',p.doc.name,'FileText',p.id)).join('')+
 account.reports.map(r=>`<div class="soft stack"><p>${h(r.note)}</p>${btn('open','Открыть проект','outline',r.pid)}${btn('hide','Скрыть','outline',r.pid)}${btn('dismiss','Отклонить жалобу','text',r.pid)}</div>`).join('')||'Новых заявок нет');
 if(key==='history')show('История оплат',account.orders.map(o=>`<div class="box"><p>${date(o.ts)} · ${statuses[o.state]} · 990 ₽</p>${o.state==='paid'?btn('refunded','Тестовый возврат','text',o.id):o.state==='pending'?btn('continue','К оплате','text',o.id):''}</div>`).join('')||'Пока нет оплат');
 if(key==='alerts'){
  show('Уведомления',`<div>${account.alerts.map(a=>menu('open','Новый проект · '+a.title,'Bell',a.pid)).join('')||'Новых совпадений пока нет'}</div>
  <h3>Сохранённые поиски</h3>${account.searches.map(s=>`<div class="row spread">${btn('applySearch',h(s.title),'text',s.id)}${ib('forget','Trash2','Удалить поиск',s.id)}</div>`).join('')||'<p class="copy">Откройте фильтры и нажмите «Сохранить поиск».</p>'}`);
  await api('read',{});await load();
 }
}
function review(id){
 const p=account.queue.find(x=>x.id===id);
 show('Проверка',`${details(p.doc)}<p>${h(p.doc.details)}</p>
 ${btn('approve','Опубликовать','primary',id)}${btn('reject','На доработку','outline',id)}`,'queue');
}
function noteDialog(mode,id){
 const title={reject:'Причина отклонения',report:'Жалоба',archive:'Снять с публикации',hide:'Почему скрываем проект?'}[mode];
 show(title,`<form id="note" data-mode="${mode}" data-id="${id}">${mode==='archive'?'<select name="note"><option>Продано</option><option>Передумал</option><option>Другое</option></select>':area('Комментарий','note','','required maxlength="500"')}${submit('Подтвердить')}</form>`)
}
function guides(){
 show('Как передать проект',`<p class="copy">Чек-лист для обсуждения с другой стороной. Сделка проходит вне Micrup.</p>
 ${['Согласуйте перечень кода, прав, доменов, интеграций и исключений.','Проверьте показатели, расходы и лицензии. Обсудите конфиденциальность до обмена документами.','Согласуйте с юристом договор, способ подписания и акт передачи. Обсудите с банком порядок расчётов.','Проверьте запуск из переданной копии. Зафиксируйте смену доступов и результат приёмки.','Определите срок и объём помощи после продажи. Снимите объявление с публикации.'].map((t,i)=>`<label class="choice"><input type="checkbox" data-guide="${i}" ${localStorage.getItem('guide.'+data.me?.id+'.'+i)?'checked':''}>${t}</label>`).join('')}`)
}
function newSearch(){
 show('Сохранить поиск',`<form id="newSearch">${field('Название','title',filters.q||filters.type||'Моя подборка','required maxlength="80"')}<small>Сообщим здесь о новых проектах по этим критериям.</small>${submit('Сохранить')}</form>`)
}
async function act(action,id){
 switch(action){
  case 'home': case 'reset':return go('catalog');
  case 'tab':return id==='saved'?guard(()=>go(id)):go(id);
  case 'close':return close();
  case 'open':return openProject(id);
  case 'backProject':return openProject(current.id,false);
  case 'login':return login();
  case 'register':return login(true);
  case 'demo':return authenticate({mode:'demo',id});
  case 'logout':await api('auth',{mode:'logout'});account={};editing=current=orderId=afterPay=null;return go('catalog');
  case 'editProfile':return editProfile();
  case 'contactSettings':editProfile();$('#profile').dataset.edit='yes';return;
  case 'favorite':return guard(async()=>{
    const on=!data.favorites.includes(id);
    await api('favorite',{id,on});await load();
    if(dialog.open)await openProject(id,false);
    toast(on?'Добавлено в избранное':'Удалено из избранного');
  });
  case 'filters':return filterDialog();
  case 'find':clearTimeout(searchTimer);filters.q=$('#q').value;return load(true);
  case 'type':filters.type=id;filters.tab='';return load();
  case 'personal':return guard(()=>{filters.tab='personal';filters.sort='new';return load()});
  case 'clear':await api('clear',{});return load();
  case 'seller':return seller();
  case 'contract':return guard(()=>contractForm(id));
  case 'recordPayment':return guard(()=>recordPayment(id));
  case 'documents':return guard(documents);
  case 'reveal':return guard(reveal);
  case 'copy':await navigator.clipboard.writeText($('#contact').textContent);return toast('Скопировано');
  case 'billing':return billing();
  case 'continue':orderId=id;afterPay=null;return pay();
  case 'pay':return pay();
  case 'paid':case 'cancelled':case 'refunded':return simulate(action,id);
  case 'create':return guard(()=>edit(''));
  case 'edit':return edit(id);
  case 'draft':return sendDoc('draft');
  case 'removeUpload':delete editing.doc[id];persist();return wizard();
  case 'prev':persist();step--;return wizard();
  case 'mine':case 'queue':case 'history':case 'alerts':return panel(action);
  case 'review':return review(id);
  case 'approve':await api('approve',{id,revision:account.queue.find(p=>p.id===id).revision});await load();return panel('queue');
  case 'dismiss':await api('dismiss',{id});return panel('queue');
  case 'archive':case 'reject':case 'hide':return noteDialog(action,id);
  case 'report':return guard(()=>noteDialog('report',current.id));
  case 'guides':return guides();
  case 'saveSearch':if(readFilters())return guard(()=>active()?newSearch():billing(false,newSearch));return;
  case 'applySearch':filters=JSON.parse(account.searches.find(s=>s.id===id).filters);tab='catalog';close();return load();
  case 'forget':await api('forget',{id});return panel('alerts');
 }
}
async function submitForm(form){
 const values=formData(form);
 switch(form.id){
  case 'login':return authenticate({...values,mode:form.dataset.mode});
  case 'contract':return createContract(form,values);
  case 'filters':if(readFilters()){close();await load()}return;
  case 'profile':await api('profile',{...values,consent:!!values.consent});await load();if(form.dataset.edit)wizard();else close();return;
  case 'editor':persist();if(step===4)return sendDoc('submit');step++;return wizard();
  case 'newSearch':await api('search',{...values,filters});close();await load();toast('Поиск сохранён');return;
  case 'note':{
   const {id,mode}=form.dataset;
   await api(mode,{id,...values,revision:account.queue?.find(p=>p.id===id)?.revision});
   close();await load();
   if(mode==='report')return toast('Жалоба отправлена');
   return panel(mode==='archive'?'mine':'queue');
  }
 }
}
async function run(button,fn){
 if(button)button.disabled=true;
 try{await fn()}catch(e){error(e)}finally{if(button)button.disabled=false}
}
document.addEventListener('click',e=>{
 const button=e.target.closest('button[data-action]');
 if(button)run(button,()=>act(button.dataset.action,button.dataset.id));
 if(e.target===dialog){const r=dialog.getBoundingClientRect();if(e.clientX<r.left||e.clientX>r.right||e.clientY<r.top||e.clientY>r.bottom)close()}
});
document.addEventListener('submit',e=>{e.preventDefault();run(e.submitter,()=>submitForm(e.target))});
document.addEventListener('keydown',e=>{
 if(e.target.id==='q'&&e.key==='Enter'){e.target.blur();act('find').catch(error)}
});
document.addEventListener('input',e=>{
 if(e.target.id==='q'){
  filters.q=e.target.value;
  clearTimeout(searchTimer);
  searchTimer=setTimeout(()=>load(true).catch(error),180);
 }
 if(e.target.closest('#editor'))persist();
});
document.addEventListener('change',e=>{
 if(e.target.dataset.upload)resizeImage(e.target).catch(error);
 if(e.target.id==='sort'){filters.sort=e.target.value;load().catch(error)}
 if(e.target.dataset.guide){
  const key='guide.'+data.me?.id+'.'+e.target.dataset.guide;
  if(e.target.checked)localStorage.setItem(key,'1');else localStorage.removeItem(key)
 }
});
dialog.addEventListener('cancel',e=>{e.preventDefault();close()});
window.micrupBack=()=>{
 if(dialog.open){
  const back=$('.dialogHead button[data-action]:not([data-action=close])');
  if(back)back.click();else close();
  return true;
 }
 if(tab!=='catalog'){go('catalog').catch(error);return true}
 return false;
};
load().catch(()=>{$('main').innerHTML=`<section class="empty"><h3>Нет связи с сервером</h3>${btn('home','Повторить')}</section>`});
if('serviceWorker' in navigator)navigator.serviceWorker.register('/sw.js').catch(()=>{});
