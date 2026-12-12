const assert=require('node:assert/strict');
const {chromium}=require('playwright');
const host='http://127.0.0.1:8182/';
(async()=>{
 const browser=await chromium.launch({channel:'chrome'});
 const p=await browser.newPage({viewport:{width:390,height:844},isMobile:true,hasTouch:true});
 const errors=[];
 p.on('pageerror',e=>{errors.push(e);console.error(e)});
 p.setDefaultTimeout(4500);
 const click=name=>p.getByRole('button',{name,exact:true}).first().click();
 const expect=text=>p.getByText(text,{exact:true}).first().waitFor();
 const fill=(k,v)=>p.locator('[name="'+k+'"]').fill(v);
 const act=k=>p.locator('[data-action="'+k+'"]').first().click();
 const none=()=>p.locator('dialog').waitFor({state:'hidden'});
 try{
 await p.goto(host);await expect('Flowly');
 for(const width of [320,360,390,430,768,1024,1440]){
   await p.setViewportSize({width,height:844});
   assert(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),'overflow '+width);
 }
 await p.setViewportSize({width:390,height:844});
 await click('Фильтры');await fill('max','500000');await fill('hours','6');
 await p.locator('dialog').getByText('Kotlin',{exact:true}).click();
 await click('Применить');await click('Telegram-боты');
 await click('Открыть SlotBot');await expect('2 000 ₽');
 await p.screenshot({path:'target/details.png',animations:'disabled'});
 await act('seller');await click('Показать контакты');await click('Покупатель');
 if(await p.getByText('Подписка Micrup',{exact:true}).isVisible()||await p.locator('[data-action="pay"]').isVisible()){
   await click('Оформить подписку');await click('Подтвердить оплату');
 }else{
   await p.locator('[data-action="pay"], #contact').waitFor();
   if(await p.locator('[data-action="pay"]').isVisible()){await click('Оформить подписку');await click('Подтвердить оплату')}
 }
 await expect('seller@example.com');await click('Закрыть');
 const mark=p.locator('article').filter({hasText:'SlotBot'}).locator('[data-action="favorite"]');
 if((await mark.getAttribute('aria-label'))==='В избранное') await mark.click();
 await click('Избранное');await expect('SlotBot');
 await click('Профиль');await click('Выйти');await click('Разместить');await click('Продавец');
 console.log('PASS mobile dimensions, filtering, seller, access and favorites');
 const name='Bot '+Date.now();
 await fill('name',name);await p.reload();await click('Разместить');
 assert.equal(await p.locator('[name="name"]').inputValue(),name);
 await fill('description','Запись клиентов');await fill('price','245000');
 await p.locator('[data-upload="image"]').setInputFiles('src/main/resources/static/icon-192.png');
 await p.getByAltText('Предпросмотр').waitFor();
 await click('Далее');
 await fill('month','2026-01');await fill('revenue','5000');await fill('cost','0');await fill('clients','10');
 await p.locator('[data-upload="proof"]').setInputFiles('src/main/resources/static/icon-512.png');
 await p.getByAltText('Предпросмотр').waitFor();
 await click('Далее');
 await fill('stack','Kotlin');await fill('hours','2');await fill('support','Помощь');await click('Далее');
 await fill('assets','Код');await fill('reason','Новый проект');await click('Далее');await click('Отправить на модерацию');
 await expect('Мои проекты');await click('Закрыть');
 await click('Профиль');await click('Выйти');await click('Профиль');await click('Войти или зарегистрироваться');await click('Модератор');
 await click('Модерация');await click(name);await p.getByAltText('Подтверждение показателей').waitFor();
 await click('Опубликовать');await p.locator('dialog').getByText(name,{exact:true}).waitFor({state:'hidden'});
 await click('Закрыть');await click('Каталог');await expect(name);
 const catalog=(await (await p.request.get(host+'api/v1/projects')).json()).items;
 const item=catalog.find(project=>project.name===name);
 assert(!item.proof&&!item.image);
 const card=await (await p.request.get(host+'api/v1/projects/'+item.id)).json();
 assert(!card.proof&&card.image.startsWith('data:image/jpeg;base64,'));
 console.log('PASS photo upload, private evidence and public preview');
 await p.locator('#q').fill('zzzznonexistent');await expect('Проекты не найдены');
 await click('Показать весь каталог');await expect('Flowly');
 assert.equal(errors.length,0);
 console.log('PASS draft restore, submission, moderation, publication and empty state');
 }catch(e){console.error(e,await p.locator('dialog').innerText().catch(()=>''));await p.screenshot({path:'target/fail.png'});process.exitCode=1}
 finally{await browser.close()}
})();
