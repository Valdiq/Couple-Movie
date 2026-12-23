import {describe, expect, it} from 'vitest';
import {canOfferInstall, isPublicPath, isServerUnreachable, PROTECTED_PATHS, PUBLIC_PATHS, signedOutRedirect} from './publicRoutes';
import {PAGES} from '@/pages.config';

describe('isPublicPath', () => {
    it.each([
        '/reset-password', '/verify-email', '/forgot-password', '/Login', '/Register', '/Welcome',
        '/oauth2/redirect', '/Pricing', '/Search', '/Trending', '/pricing/',
    ])('%s is public', (path) => {
        expect(isPublicPath(path)).toBe(true);
    });

    it.each(['/', '/Home', '/Favorites', '/Couple', '/Profile', '/Group', '/favorites/'])(
        '%s needs an account', (path) => {
            expect(isPublicPath(path)).toBe(false);
        });

    it('treats unknown paths (404) as public', () => {
        expect(isPublicPath('/no-such-page')).toBe(true);
    });

    it('classifies every page in pages.config', () => {
        const all = [...PUBLIC_PATHS, ...PROTECTED_PATHS];
        for (const key of Object.keys(PAGES)) {
            expect(all).toContain(`/${key}`.toLowerCase());
        }
    });
});

describe('signedOutRedirect', () => {
    it('sends signed-out visitors from the site root to the landing page', () => {
        expect(signedOutRedirect('/')).toBe('/welcome');
        expect(signedOutRedirect('')).toBe('/welcome');
    });

    it.each(['/Home', '/favorites', '/profile/'])('sends %s to login', (path) => {
        expect(signedOutRedirect(path)).toBe('/login');
    });
});

describe('canOfferInstall', () => {
    it('keeps the install card off the landing page and the account forms only', () => {
        expect(['/Welcome', '/Login', '/register/', '/forgot-password', '/reset-password'].some(canOfferInstall)).toBe(false);
        expect(['/', '/Home', '/Search', '/Trending', '/Pricing'].every(canOfferInstall)).toBe(true);
    });
});

describe('isServerUnreachable', () => {
    it('is true for network errors and 5xx', () => {
        expect(isServerUnreachable(new Error('Network Error'))).toBe(true);
        expect(isServerUnreachable({response: {status: 502}})).toBe(true);
    });

    it('is false for 4xx', () => {
        expect(isServerUnreachable({response: {status: 401}})).toBe(false);
        expect(isServerUnreachable({response: {status: 404}})).toBe(false);
    });
});
