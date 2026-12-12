
const $ = selector => document.querySelector(selector);
const h = (s='') => String(s??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const money = v => v == null ? 'Нет данных' : Number(v).toLocaleString('ru-RU')+' ₽';
const date = n => new Date(n).toLocaleDateString('ru-RU');
const icon = (name,size=20) => `<svg width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.85" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${icons[name].map(([tag,props])=>`<${tag} ${Object.entries(props).map(([k,v])=>`${k}="${v}"`).join(' ')}/>`).join('')}</svg>`;
const marks = {
 flow:'<path d="M6 22 17 10h10L16 22zm8 8 11-12h10L24 30z" fill="#fff"/><path d="m16 22 6-7-5-5L6 22z" opacity=".23" fill="white"/>',
 calendar:'<rect x="7" y="9" width="26" height="25" rx="7" fill="white"/><path d="M14 6v6m12-6v6" stroke="white" stroke-width="3.5" stroke-linecap="round"/><path d="m14 22 4 4 8-9" stroke="#159dec" stroke-width="3.2" stroke-linejoin="round" stroke-linecap="round" fill="none"/>',
 finch:'<path d="M6 13q10 0 15 7Q22 6 36 7l-4 5 4 1-7 4q-3 14-21 16l7-7z" fill="#133b26"/><circle cx="27" cy="12" r="1.3" fill="#cdff72"/>',
 pulse:'<path d="M5 22h7l5-13 6 22 5-13h7" fill="none" stroke="white" stroke-width="4" stroke-linejoin="round" stroke-linecap="round"/>',
 lingua:'<path d="M5 19a15 14 0 1 1 9 13l-8 2 2-7z" fill="#821843"/><path d="M14 17v4m12-4v4" stroke="#ffbad3" stroke-width="3" stroke-linecap="round"/>',
 cloud:'<path d="M12 30a8 8 0 0 1-1-16 10 10 0 0 1 19 3 6.5 6.5 0 0 1 0 13z" fill="white"/><path d="m13 23 14-6-5 10-2-4z" fill="#425ce8"/>',
 map:'<path fill="white" d="M5 11 14 7v23l-9 4zm12-4 7 4v23l-7-4zm10 4 8-4v23l-8 4z"/>',
 habit:'<circle cx="20" cy="20" r="14" fill="none" stroke="white" stroke-width="3"/><path d="m13 20 5 5 9-10" fill="none" stroke="white" stroke-width="3"/>',
 chat:'<path d="M6 18a14 13 0 1 1 12 13l-11 3 2-8z" fill="#123925"/><path d="M13 18h14" stroke="#d3ff6e" stroke-width="3" stroke-dasharray="3 2"/>'
};
function logo(p){
 return `<span class="logo ${h(p.color)}">${marks[p.icon]?`<svg viewBox="0 0 40 40">${marks[p.icon]}</svg>`:h(p.name[0])}</span>`;
}
const btn = (act,label,cls='outline',id='',attr='') => `<button type="button" class="${cls}" data-action="${act}" data-id="${h(id)}" ${attr}>${label}</button>`;
const ib = (act,name,label,id='',cls='plain') => btn(act,icon(name),cls+' square',id,`aria-label="${label}" title="${label}"`);
const submit = label => `<button class="primary wide">${label}</button>`;
const field = (label,name,value='',attr='',type='text')=>`<label class="field">${label}<input type="${type}" name="${name}" value="${h(value)}" ${attr}></label>`;
const area = (label,name,value='',attr='')=>`<label class="field">${label}<textarea name="${name}" ${attr}>${h(value)}</textarea></label>`;
const types = ['Telegram-бот','Веб-сервис','Приложение'];
const plural = ['Telegram-боты','Веб-сервисы','Приложения'];
const typeIcons = ['Send','Globe','Smartphone'];
const stamp = p=>`<div class="row stamp">${logo(p)}<div><h3>${h(p.name)}</h3><span class="muted">${h(p.type)}</span></div></div>`;
const tags = p => `<div class="tags">${p.stack.split(',').filter(Boolean).map(x=>`<span>${h(x.trim())}</span>`).join('')}</div>`;
const bookmark = id => data.favorites.includes(id)?ib('favorite','Bookmark','Убрать из избранного',id,'plain marked'):ib('favorite','Bookmark','В избранное',id);

function artwork(p){
 const kind=Object.hasOwn(marks,p.icon)?p.icon:({'Telegram-бот':'cloud','Веб-сервис':'flow','Приложение':'habit'}[p.type]||'flow');
 const index=/^demo\d+$/.test(p.id)?Number(p.id.slice(4)):p.name.length+10;
 const hue=index>8?(index*37)%360:0;
 return `<img class="artwork" alt="" src="/covers/${kind}.svg" style="--hue:${hue}deg" ${index>8?'loading="lazy"':''}>`
}
const card=p=>`<article class="card">
 <div class="art">${artwork(p)}<span class="kind">${h(p.type)}</span>${bookmark(p.id)}</div>
 <div class="summary">
  <div class="row spread headline"><h3>${h(p.name)}</h3><span class="price">${money(p.price)}</span></div>
  <p class="desc">${h(p.description)}</p>
  ${p.why?`<small class="why">${icon('Sparkles',14)}${h(p.why)}</small>`:''}
  <div class="stats">
   <span title="Выручка за месяц"><span class="sr">Выручка </span>${icon('TrendingUp',17)}${money(p.revenue)}/мес.</span>
   <span title="Поддержка в неделю"><span class="sr">Поддержка </span>${icon('Clock',16)}${p.hours==null?'Нет данных':p.hours+' ч/нед.'}</span>
  </div>
 </div>
 <button class="cover" type="button" data-action="open" data-id="${h(p.id)}" aria-label="Открыть ${h(p.name)}"></button>
</article>`;
function header(){
 const me=data.me;
 return `<div class="bar wrap"><button class="brand plain" data-action="home"><img src="/mark.svg" alt="" width="34">Micrup</button>
 <nav aria-label="Главное меню">${[['catalog','LayoutGrid','Каталог'],['saved','Bookmark','Избранное'],['profile','UserRound','Профиль']].map(([id,i,t])=>btn('tab',icon(i,20)+t,'plain '+(tab==id?'active':''),id,tab===id?'aria-current="page"':'')).join('')}</nav>
 <div class="row actions">${me?ib('alerts','Bell','Уведомления','',me.unread?'plain badge':'plain'):''}${btn('create',icon('Plus',18)+'Разместить','primary')}</div></div>`;
}
function catalog(){
 const count=['min','max','hours','revenue','stack'].filter(k=>filters[k]).length;
 const sortOptions={new:'Сначала новые',low:'Сначала дешевле',high:'Сначала дороже',income:'По выручке'};
 const personal=filters.tab==='personal';
 return `<div class="catalogHead">
 <h1>${tab==='saved'?'Избранное':'Каталог проектов'}</h1>
 <div class="row tools"><label class="search">${icon('Search',20)}<input type="search" id="q" value="${h(filters.q)}" placeholder="Поиск проектов" aria-label="Поиск проектов"></label>
 ${btn('filters',icon('SlidersHorizontal',19)+`<span>Фильтры</span>${count?' · '+count:''}`,count?'primary':'outline','','aria-label="Фильтры"')}</div>
 <div class="row chips">${['Все',...plural].map((t,i)=>btn('type',(i?icon(typeIcons[i-1],17):'')+t,'chip '+(!personal && (filters.type||'')===(types[i-1]||'')?'selected':''),types[i-1]||'')).join('')}
 ${tab==='catalog'?btn('personal',icon('Sparkles',17)+'Для меня','chip '+(personal?'selected':'')):''}</div>
 <label class="sort">${icon('ArrowUpDown',16)}<span>${sortOptions[filters.sort||'new']}</span>${icon('ChevronDown',15)}
 <select aria-label="Сортировка" id="sort">${Object.entries(sortOptions).map(([k,v])=>`<option value="${k}" ${filters.sort===k?'selected':''}>${v}</option>`).join('')}</select></label>
 </div><div id="results">${results()}</div>`;
}
function results(){
 const personal=filters.tab==='personal';
 return (personal?`<div class="row spread hint">${data.history<3?'Посмотрите три проекта для точного подбора. Пока показываем новые.':'По вашей истории просмотров'}${btn('clear','Очистить историю','text')}</div>`:'')+
 (data.items.length?`<div class="grid">${data.items.map(card).join('')}</div>`:
 `<section class="empty">${icon(tab==='saved'?'Bookmark':'Search',32)}<h3>${tab==='saved'&&!data.favorites.length?'Здесь будут избранные проекты':'Проекты не найдены'}</h3>
 ${btn('home','Показать весь каталог')}</section>`)+
 `<p class="foot">Тестовый каталог · Данные для демонстрации</p>`;
}

