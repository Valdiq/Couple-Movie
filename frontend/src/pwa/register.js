// F-05: registers the service worker (production builds only) and tells the page when a new version is waiting.
// The new version takes over only after the user agrees (update prompt), so a page never changes under them.
import {Workbox} from 'workbox-window';

let workbox = null;
let waiting = false;
const listeners = new Set();

function emit() {
    for (const listener of listeners) listener(waiting);
}

/** Calls listener(true) when an update is waiting. Returns an unsubscribe function. */
export function onUpdateWaiting(listener) {
    listeners.add(listener);
    if (waiting) listener(true);
    return () => listeners.delete(listener);
}

/** Activates the waiting version, then reloads the page once it controls it. */
export function applyUpdate() {
    if (!workbox) return;
    workbox.addEventListener('controlling', () => window.location.reload());
    workbox.messageSkipWaiting();
}

export function registerServiceWorker({enabled = import.meta.env.PROD, nav = navigator} = {}) {
    if (!enabled || !('serviceWorker' in nav)) return null;
    workbox = new Workbox('/sw.js', {scope: '/'});
    workbox.addEventListener('waiting', () => {
        waiting = true;
        emit();
    });
    workbox.register().catch(() => {
        // No service worker: the site still works, only offline start and push are missing.
    });
    // A long-open tab checks for a new version every hour.
    setInterval(() => workbox.update().catch(() => {}), 60 * 60 * 1000);
    return workbox;
}

/** For tests. */
export function resetForTests() {
    workbox = null;
    waiting = false;
    listeners.clear();
}
