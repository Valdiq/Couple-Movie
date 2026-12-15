import {afterEach, describe, expect, it, vi} from 'vitest';

// IMP-11: the API location comes only from VITE_API_URL (no hardcoded Cloud Run URL).
const load = async (value) => {
    vi.resetModules();
    vi.stubEnv('VITE_API_URL', value);
    return import('./config');
};

describe('API config', () => {
    afterEach(() => vi.unstubAllEnvs());

    it('builds the API and Google login URLs from VITE_API_URL', async () => {
        const cfg = await load('https://api.example.test/');
        expect(cfg.API_BASE_URL).toBe('https://api.example.test/api/v1');
        expect(cfg.GOOGLE_LOGIN_URL).toBe('https://api.example.test/oauth2/authorization/google');
    });

    it('stays same-origin when VITE_API_URL is empty (dev server proxy)', async () => {
        const cfg = await load('');
        expect(cfg.API_BASE_URL).toBe('/api/v1');
    });
});
