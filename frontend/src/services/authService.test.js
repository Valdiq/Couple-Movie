import {afterEach, describe, expect, it} from 'vitest';
import api from '@/api/axios';
import {authService} from './authService';

const realAdapter = api.defaults.adapter;
const realLocation = window.location;

describe('authService.getCurrentUser', () => {
    afterEach(() => {
        api.defaults.adapter = realAdapter;
        window.location = realLocation;
    });

    it('returns null when not signed in', async () => {
        delete window.location;
        window.location = {pathname: '/reset-password', href: 'http://localhost/reset-password'};
        api.defaults.adapter = () => Promise.reject(Object.assign(new Error('401'), {response: {status: 401, headers: {}}}));
        await expect(authService.getCurrentUser()).resolves.toBeNull();
    });

    it('throws when the server cannot be reached', async () => {
        api.defaults.adapter = () => Promise.reject(new Error('Network Error'));
        await expect(authService.getCurrentUser()).rejects.toThrow('Network Error');
    });

    it('throws on a 503', async () => {
        api.defaults.adapter = () => Promise.reject(Object.assign(new Error('503'), {response: {status: 503, headers: {}}}));
        await expect(authService.getCurrentUser()).rejects.toThrow('503');
    });
});
