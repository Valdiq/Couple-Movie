// F-05: when to offer "install the app". Android and desktop Chrome fire beforeinstallprompt; iOS Safari has no
// install API, so it gets a short "Share, then Add to Home Screen" hint. Nothing shows inside the installed app.
export const DISMISS_KEY = 'cm_install_dismissed';
const DISMISS_DAYS = 30;

export function isStandalone(win = window) {
    return Boolean(win.matchMedia?.('(display-mode: standalone)').matches || win.navigator?.standalone === true);
}

/** iPhone or iPad Safari (iPadOS reports itself as a Mac with touch). Other iOS browsers cannot install. */
export function isIosSafari(nav = navigator) {
    const ua = nav.userAgent || '';
    const ios = /iPhone|iPad|iPod/.test(ua) || (/Macintosh/.test(ua) && nav.maxTouchPoints > 1);
    return ios && /Safari/.test(ua) && !/CriOS|FxiOS|EdgiOS|OPiOS/.test(ua);
}

export function dismissedRecently(storage = localStorage, now = Date.now()) {
    const at = Number(storage.getItem(DISMISS_KEY));
    return Number.isFinite(at) && at > 0 && now - at < DISMISS_DAYS * 24 * 60 * 60 * 1000;
}

export function rememberDismiss(storage = localStorage, now = Date.now()) {
    storage.setItem(DISMISS_KEY, String(now));
}
