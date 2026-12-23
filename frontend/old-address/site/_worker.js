// The whole site on an address CoupleMovie moved away from ("Redirect old address" workflow, docs/factory/deploy.md).
// Every link opens the same page on the new address. __NEW_ORIGIN__ is filled in by the workflow.
const NEW_ORIGIN = '__NEW_ORIGIN__';

// Browsers that used the old app have its service worker, which answers page loads from its own cache and would
// never see the redirect. This one replaces it, clears the cache and reloads the open pages.
const REMOVE_SERVICE_WORKER = `
self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', (event) => event.waitUntil((async () => {
    for (const key of await caches.keys()) await caches.delete(key);
    await self.registration.unregister();
    for (const page of await self.clients.matchAll({type: 'window'})) page.navigate(page.url).catch(() => {});
})()));
`;

export default {
    fetch(request) {
        const {pathname, search} = new URL(request.url);
        if (pathname === '/sw.js') { // browsers refuse a redirected service worker
            return new Response(REMOVE_SERVICE_WORKER, {
                headers: {'Content-Type': 'text/javascript', 'Cache-Control': 'no-cache'},
            });
        }
        return new Response(null, {
            status: 301,
            headers: {Location: NEW_ORIGIN + pathname + search, 'Cache-Control': 'max-age=3600'},
        });
    },
};
