// Lưu sẵn các file của app trên máy để mở nhanh và dùng được khi mất mạng
const C='kho-v1';
self.addEventListener('install',e=>{self.skipWaiting()});
self.addEventListener('activate',e=>{e.waitUntil(self.clients.claim())});
self.addEventListener('fetch',e=>{const u=new URL(e.request.url);
  if(e.request.method!=='GET'||u.origin!==location.origin)return;
  const big=/\.(js|traineddata|png|webmanifest)$/.test(u.pathname)&&!/sw\.js$/.test(u.pathname);
  if(big){e.respondWith(caches.open(C).then(c=>c.match(e.request).then(r=>r||fetch(e.request).then(n=>{if(n.ok)c.put(e.request,n.clone());return n}))));return}
  // trang chính: lấy bản mới nếu có mạng, mất mạng thì dùng bản đã lưu
  e.respondWith(fetch(e.request).then(n=>{if(n.ok)caches.open(C).then(c=>c.put(e.request,n.clone()));return n}).catch(()=>caches.match(e.request)))});
