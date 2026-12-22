/* إقرأ — Service Worker: كاشات مقسّمة مرقّمة بالإصدار (دراسة 03/06)
   - الواجهة: كاش أولًا وتحديث بالخلفية، يُستبدل مع كل إصدار واجهة.
   - صفحات المصحف (CDN بإصدار ثابت v0.8.0): كاش منفصل لا يُمسح مع
     تحديث الواجهة، فالقلب لحظي حتى بعد تحديث الموقع.
   - الخطوط: كاش أولًا. API: شبكة دائمًا ما عدا config. */
const SHELL = "iqra-shell-v27";
const PAGES = "iqra-pages-qvp-v0.8.0";
const CORE = ["/", "/static/style.css?v=27", "/static/app.js?v=27",
  "/static/vodafone-cash.png", "/static/login-hero.webp",
  "/static/engine/qvp.js?v=20"];

self.addEventListener("install", e => {
  e.waitUntil(caches.open(SHELL).then(c => c.addAll(CORE)).then(() => self.skipWaiting()));
});
self.addEventListener("activate", e => {
  e.waitUntil(caches.keys()
    .then(keys => Promise.all(keys
      .filter(k => k !== SHELL && k !== PAGES)
      .map(k => caches.delete(k))))
    .then(() => self.clients.claim()));
});
self.addEventListener("fetch", e => {
  const url = new URL(e.request.url);
  if (e.request.method !== "GET") return;
  // صفحات المصحف من CDN المحرك: كاش صفحات دائم بإصدارها
  if (url.hostname === "cdn.quran.ws") {
    e.respondWith(caches.open(PAGES).then(async c => {
      const hit = await c.match(e.request);
      if (hit) return hit;
      const res = await fetch(e.request);
      if (res.ok || res.type === "opaque") c.put(e.request, res.clone());
      return res;
    }));
    return;
  }
  // الخطوط: كاش أولًا (ثابتة)
  if (url.hostname === "fonts.gstatic.com" || url.hostname === "fonts.googleapis.com") {
    e.respondWith(caches.open(SHELL).then(async c => {
      const hit = await c.match(e.request);
      if (hit) return hit;
      const res = await fetch(e.request);
      if (res.ok || res.type === "opaque") c.put(e.request, res.clone());
      return res;
    }));
    return;
  }
  if (url.origin !== location.origin) return;
  // API: شبكة دايمًا (بيانات حية)، ما عدا config كاش مع تحديث بالخلفية
  if (url.pathname.startsWith("/api/")) {
    if (url.pathname === "/api/config") {
      e.respondWith(caches.open(SHELL).then(async c => {
        const hit = await c.match(e.request);
        const net = fetch(e.request).then(res => {
          if (res.ok) c.put(e.request, res.clone());
          return res;
        }).catch(() => hit);
        return hit || net;
      }));
    }
    return;
  }
  // الواجهة والملفات الثابتة: كاش أولًا وتحديث بالخلفية
  e.respondWith(caches.open(SHELL).then(async c => {
    const hit = await c.match(e.request, { ignoreSearch: url.pathname === "/" });
    const net = fetch(e.request).then(res => {
      if (res.ok) c.put(e.request, res.clone());
      return res;
    }).catch(() => hit);
    return hit || net;
  }));
});
