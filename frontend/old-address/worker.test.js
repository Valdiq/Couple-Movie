import {expect, it} from 'vitest';
import worker from './site/_worker.js';

const get = (path) => worker.fetch(new Request(`https://old.example${path}`));

it('sends every link to the same page on the new address', () => {
    const response = get('/reset-password?token=a%2Bb');
    expect(response.status).toBe(301);
    expect(response.headers.get('Location')).toBe('__NEW_ORIGIN__/reset-password?token=a%2Bb');
});

it('serves the service worker that removes the old app, not a redirect', async () => {
    const response = get('/sw.js');
    expect(response.status).toBe(200);
    expect(await response.text()).toContain('registration.unregister()');
});
