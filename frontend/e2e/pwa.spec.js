// F-05: the site is installable: the manifest is served and valid, and the service worker registers, takes over
// the page and precaches the app shell, so a page load works offline. API responses are never cached.
import {expect, test} from '@playwright/test';

test.use({storageState: {cookies: [], origins: []}});

test('serves a valid manifest and registers the service worker', async ({page, context}) => {
    await page.goto('/');
    const href = await page.locator('link[rel="manifest"]').getAttribute('href');
    const manifest = await (await page.request.get(href)).json();
    expect(manifest).toMatchObject({name: 'CoupleMovie', short_name: 'CoupleMovie', display: 'standalone', start_url: '/'});
    expect(manifest.icons.map((i) => i.sizes)).toEqual(expect.arrayContaining(['192x192', '512x512']));
    expect(manifest.icons.some((i) => i.purpose === 'maskable')).toBe(true);
    for (const icon of manifest.icons) {
        expect((await page.request.get(icon.src)).status(), icon.src).toBe(200);
    }

    const scope = await page.evaluate(async () => (await navigator.serviceWorker.ready).scope);
    expect(new URL(scope).pathname).toBe('/');

    const cached = await page.evaluate(async () => {
        const urls = [];
        for (const name of await caches.keys()) {
            for (const request of await (await caches.open(name)).keys()) urls.push(request.url);
        }
        return urls;
    });
    expect(cached.some((u) => u.includes('index.html'))).toBe(true);
    expect(cached.filter((u) => u.includes('/api/'))).toEqual([]);

    // Offline, a reload is answered from the cached app shell.
    await page.reload();
    await page.waitForFunction(() => navigator.serviceWorker.controller !== null);
    await context.setOffline(true);
    await page.goto('/Pricing');
    await expect(page.locator('#root')).not.toBeEmpty();
    await context.setOffline(false);
});
