// Service Worker minimal untuk kompatibilitas WebView & PWA lokal
self.addEventListener('install', function (event) {
  self.skipWaiting();
});

self.addEventListener('activate', function (event) {
  event.waitUntil(self.clients.claim());
});

// Bypass semua request GAS / Google agar sinkronisasi selalu live
self.addEventListener('fetch', function () {});
