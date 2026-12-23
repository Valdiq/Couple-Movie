/* global self */
// F-05: CoupleMovie's service worker. Precaches the built app (the app shell), answers page loads from it when the
// network is down (the app then shows its offline screen), and shows push notifications. It never caches API
// responses: the API is another origin and no runtime caching route exists, so personal data stays out of caches.
import {cleanupOutdatedCaches, createHandlerBoundToURL, precacheAndRoute} from 'workbox-precaching';
import {NavigationRoute, registerRoute} from 'workbox-routing';
import {pushNotification, safePath} from './pwa/pushText.js';

const bundles = {};
for (const [path, data] of Object.entries(import.meta.glob('./locales/*/push.json', {eager: true, import: 'default'}))) {
    bundles[path.split('/')[2]] = data;
}

cleanupOutdatedCaches();
precacheAndRoute(self.__WB_MANIFEST);

// Every in-app page load gets the precached index.html, online or offline; a new deploy ships a new one with the
// new service worker. Static files the server serves directly are left alone.
registerRoute(new NavigationRoute(createHandlerBoundToURL('/index.html'), {
    denylist: [/^\/(icons|assets)\//, /\.[a-z0-9]+$/i],
}));

// The page asks the waiting worker to take over after the user agreed to reload (update prompt).
self.addEventListener('message', (event) => {
    if (event.data?.type === 'SKIP_WAITING') self.skipWaiting();
});

self.addEventListener('push', (event) => {
    let payload = null;
    try {
        payload = event.data ? event.data.json() : null;
    } catch {
        payload = null;
    }
    const note = pushNotification(payload, bundles);
    if (!note) return;
    event.waitUntil(self.registration.showNotification(note.title, {
        body: note.body,
        tag: note.tag,
        renotify: true,
        icon: '/icons/icon-192.png?v=2',
        badge: '/icons/badge-96.png?v=2',
        data: {url: note.url},
    }));
});

self.addEventListener('notificationclick', (event) => {
    event.notification.close();
    const target = new URL(safePath(event.notification.data?.url), self.location.origin).href;
    event.waitUntil((async () => {
        const windows = await self.clients.matchAll({type: 'window', includeUncontrolled: true});
        const open = windows.find((w) => new URL(w.url).origin === self.location.origin);
        if (open) {
            await open.focus();
            if ('navigate' in open) await open.navigate(target).catch(() => {});
            return;
        }
        await self.clients.openWindow(target);
    })());
});

// A browser that rotates its push subscription re-registers when the app is next opened (usePushSubscription).
