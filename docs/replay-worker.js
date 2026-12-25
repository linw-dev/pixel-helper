// The browser fetches only public viewer assets here. The page reads CSVs via File.text().
const cacheName = "pixel-helper-replay";
const assets = ["replay.html", "replay.webmanifest", "replay-192.png", "replay-512.png"]
  .map(path => new URL(path, self.location).href);

self.addEventListener("install", event => {
  event.waitUntil(caches.open(cacheName).then(cache => cache.addAll(assets)));
});

self.addEventListener("fetch", event => {
  const url = new URL(event.request.url);
  url.hash = "";
  // Both languages use the same HTML, including when the viewer reopens offline.
  if (url.search === "?lang=zh" || url.search === "?lang=en") url.search = "";
  if (event.request.method !== "GET" || !assets.includes(url.href)) return;
  const online = fetch(event.request);
  // A failed cache update must not replace a working online page with an old copy.
  event.waitUntil(online.then(response => {
    if (!response.ok) return;
    const copy = response.clone();
    return caches.open(cacheName).then(cache => cache.put(url.href, copy));
  }).catch(() => {}));
  event.respondWith(online.catch(() => caches.match(url.href, {cacheName})));
});
