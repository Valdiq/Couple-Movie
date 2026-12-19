import {describe, expect, it} from 'vitest';
import {dismissedRecently, isIosSafari, isStandalone, rememberDismiss} from '@/pwa/install';
import {keyBytes} from '@/pwa/push';

const nav = (userAgent, maxTouchPoints = 0) => ({userAgent, maxTouchPoints});

describe('install prompt rules (F-05)', () => {
    it('offers the iOS hint only in Safari on iPhone or iPad', () => {
        expect(isIosSafari(nav('Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 Version/17.0 Mobile/15E148 Safari/604.1'))).toBe(true);
        expect(isIosSafari(nav('Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 Version/17.0 Safari/605.1.15', 5))).toBe(true);
        expect(isIosSafari(nav('Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) CriOS/120.0 Mobile/15E148 Safari/604.1'))).toBe(false);
        expect(isIosSafari(nav('Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 Version/17.0 Safari/605.1.15'))).toBe(false);
        expect(isIosSafari(nav('Mozilla/5.0 (Linux; Android 14) Chrome/120.0 Mobile Safari/537.36'))).toBe(false);
    });

    it('knows when it already runs as the installed app', () => {
        expect(isStandalone({matchMedia: () => ({matches: true}), navigator: {}})).toBe(true);
        expect(isStandalone({matchMedia: () => ({matches: false}), navigator: {standalone: true}})).toBe(true);
        expect(isStandalone({matchMedia: () => ({matches: false}), navigator: {}})).toBe(false);
    });

    it('stays quiet for 30 days after "Not now"', () => {
        const now = Date.UTC(2026, 0, 1);
        expect(dismissedRecently(localStorage, now)).toBe(false);
        rememberDismiss(localStorage, now);
        expect(dismissedRecently(localStorage, now + 29 * 86_400_000)).toBe(true);
        expect(dismissedRecently(localStorage, now + 31 * 86_400_000)).toBe(false);
    });

    it('decodes the VAPID public key to raw bytes', () => {
        const bytes = keyBytes('BAEC_-8');
        expect(Array.from(bytes)).toEqual([4, 1, 2, 255, 239]);
    });
});
