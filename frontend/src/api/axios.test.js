import {afterEach, beforeEach, describe, expect, it} from 'vitest';
import api from './axios';

const realLocation = window.location;

const setPath = (pathname) => {
    delete window.location;
    window.location = {pathname, href: `http://localhost${pathname}`};
};

const reply401 = () => Promise.reject(Object.assign(new Error('401'), {
    response: {status: 401, data: {}, headers: {}},
}));

describe('401 interceptor', () => {
    beforeEach(() => {
        api.defaults.adapter = reply401;
        localStorage.setItem('jwt', 'dummy-token');
        sessionStorage.setItem('couple_movie_chat_x', '1');
    });

    afterEach(() => {
        window.location = realLocation;
    });

    it.each(['/reset-password', '/verify-email', '/forgot-password', '/Pricing', '/Search', '/Trending', '/missing-page'])(
        'does not redirect from public path %s', async (path) => {
            setPath(path);
            await expect(api.get('/auth/me')).rejects.toBeTruthy();
            expect(window.location.href).toBe(`http://localhost${path}`);
            expect(localStorage.getItem('jwt')).toBeNull();
            expect(sessionStorage.getItem('couple_movie_chat_x')).toBeNull();
        });

    it.each(['/Favorites', '/Home', '/Couple'])('redirects to login from protected path %s', async (path) => {
        setPath(path);
        await expect(api.get('/auth/me')).rejects.toBeTruthy();
        expect(window.location.href).toBe('/login');
    });

    it('sends a signed-out visitor at the site root to the public landing page', async () => {
        setPath('/');
        await expect(api.get('/auth/me')).rejects.toBeTruthy();
        expect(window.location.href).toBe('/welcome');
    });
});
