const cacheName = "micrup-shell-ios";
const shell = ["/","/style.css","/icons.js","/ui.js","/app.js","/mark.svg","/manrope-latin-wght-normal.woff2","/manrope-cyrillic-wght-normal.woff2"];
self.addEventListener("install", e=>e.waitUntil(caches.open(cacheName).then(c=>c.addAll(shell)).then(()=>self.skipWaiting())));
self.addEventListener("activate", e=>e.waitUntil(self.clients.claim()));
self.addEventListener("fetch", e=>{
  if(e.request.method!=="GET")return;
  const u=new URL(e.request.url);
  if(u.origin!==location.origin || !shell.includes(u.pathname))return;
  e.respondWith(fetch(e.request).catch(()=>caches.match(u.pathname)));
});


