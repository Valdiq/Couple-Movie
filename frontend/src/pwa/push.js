// F-05: this browser's push subscription. Permission is asked only from enablePush, which runs on a button click.
import api from '@/api/axios';
import {currentLanguage} from '@/i18n';

export function pushSupported(win = window) {
    return 'serviceWorker' in win.navigator && 'PushManager' in win && 'Notification' in win;
}

/** VAPID keys are base64url; the browser wants the raw bytes. */
export function keyBytes(base64url) {
    const base64 = (base64url + '='.repeat((4 - (base64url.length % 4)) % 4)).replace(/-/g, '+').replace(/_/g, '/');
    return Uint8Array.from(atob(base64), (c) => c.charCodeAt(0));
}

async function registration() {
    return navigator.serviceWorker.ready;
}

export async function currentSubscription() {
    if (!pushSupported()) return null;
    const reg = await navigator.serviceWorker.getRegistration();
    return reg ? reg.pushManager.getSubscription() : null;
}

function send(subscription) {
    const json = subscription.toJSON();
    return api.post('/push/subscribe', {endpoint: json.endpoint, keys: json.keys, lang: currentLanguage()});
}

/**
 * Asks for permission (call only from a click), subscribes this browser and registers it with the server.
 * @returns 'enabled' | 'denied' | 'unsupported' | 'unavailable'
 */
export async function enablePush() {
    if (!pushSupported()) return 'unsupported';
    const {data: config} = await api.get('/push/config');
    if (!config?.enabled || !config.publicKey) return 'unavailable';
    const permission = await Notification.requestPermission();
    if (permission !== 'granted') return 'denied';
    const reg = await registration();
    let subscription = await reg.pushManager.getSubscription();
    if (subscription && !sameKey(subscription, config.publicKey)) {
        // The server's VAPID key changed: the old subscription can no longer be used.
        await subscription.unsubscribe().catch(() => {});
        subscription = null;
    }
    subscription ||= await reg.pushManager.subscribe({
        userVisibleOnly: true,
        applicationServerKey: keyBytes(config.publicKey),
    });
    await send(subscription);
    return 'enabled';
}

function sameKey(subscription, publicKey) {
    const current = subscription.options?.applicationServerKey;
    if (!current) return true;
    const a = new Uint8Array(current);
    const b = keyBytes(publicKey);
    return a.length === b.length && a.every((v, i) => v === b[i]);
}

/** Turns push off for this browser, on the server and in the browser. */
export async function disablePush() {
    const subscription = await currentSubscription();
    if (!subscription) return;
    await api.post('/push/unsubscribe', {endpoint: subscription.endpoint}).catch(() => {});
    await subscription.unsubscribe().catch(() => {});
}

/**
 * On app start for a signed-in user: re-sends an existing subscription (browsers rotate them, and the language may
 * have changed). Never asks for permission.
 */
export async function resyncPush() {
    if (!pushSupported() || Notification.permission !== 'granted') return;
    const subscription = await currentSubscription();
    if (subscription) await send(subscription).catch(() => {});
}

/** R-27: tells the server the interface language, so emails (movie nights) come in it. Never fails. */
export function sendLanguage() {
    return api.put('/push/language', {lang: currentLanguage()}).catch(() => {});
}

/** On sign-out: the next person on this browser must not get this account's notifications. */
export async function forgetPushOnSignOut() {
    try {
        await disablePush();
    } catch {
        // Signing out never fails because of push.
    }
}
