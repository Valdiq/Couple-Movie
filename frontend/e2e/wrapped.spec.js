// F-08: a couple opens last year's Wrapped (a past year opens any time, so the test does not depend on the date):
// the Couple page links to the Wrapped, the cards step with the keyboard, a card is saved as an image with names
// hidden, the private link is copied, and someone outside the couple cannot open it. The page passes the axe gate.
import {expect, test} from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import {API, SEED_MOVIE, createVerifiedUser, loginViaUi, sql} from './helpers.js';

const TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'best-practice'];

test('a couple steps through last year\'s Wrapped and shares a card', async ({browser, request}) => {
    const alice = await createVerifiedUser(request, 'wrapa');
    const bob = await createVerifiedUser(request, 'wrapb');
    const year = new Date().getUTCFullYear() - 1;
    // Linked, Alice has Duo, and they watched the seed film together last spring.
    sql(`UPDATE users a SET partner_id = b.id FROM users b
          WHERE (a.email, b.email) IN (('${alice.email}', '${bob.email}'), ('${bob.email}', '${alice.email}'));
         UPDATE users SET subscription_plan = 'DUO' WHERE email = '${alice.email}';
         INSERT INTO couple_movies (couple_key, imdb_id, title, watch_status, user1_id, user2_id, user1_rating, user2_rating, created_at, watched_at)
         SELECT least(a.id, b.id) || ':' || greatest(a.id, b.id), '${SEED_MOVIE.id}', '${SEED_MOVIE.title}', 'WATCHED',
                least(a.id, b.id), greatest(a.id, b.id), 5, 2, '${year}-04-01', '${year}-04-02 21:00'
           FROM users a, users b WHERE a.email = '${alice.email}' AND b.email = '${bob.email}';`);

    const ctx = await browser.newContext({viewport: {width: 390, height: 844}, reducedMotion: 'reduce', acceptDownloads: true,
        permissions: ['clipboard-read', 'clipboard-write']});
    const page = await ctx.newPage();
    await loginViaUi(page, alice.email);
    await page.goto('/Couple');
    await expect(page.getByRole('link', {name: /Wrapped is ready|Look back at/})).toBeVisible();

    await page.goto(`/Wrapped?year=${year}`);
    await expect(page.getByRole('heading', {level: 1, name: 'Your Wrapped'})).toBeVisible();
    await expect(page.getByRole('heading', {level: 2, name: `Your ${year} together`})).toBeVisible();
    await expect(page.getByLabel('Year')).toHaveValue(String(year));
    await page.waitForFunction(() => document.getAnimations().every((a) => a.playState !== 'running'));
    const {violations} = await new AxeBuilder({page}).withTags(TAGS).analyze();
    expect(violations.map((v) => `${v.impact} ${v.id}`)).toEqual([]);

    // Keyboard: the story moves card by card and says where it is.
    const story = page.getByRole('region', {name: 'Your Wrapped cards'});
    await story.focus();
    await page.keyboard.press('ArrowRight');
    await expect(page.getByRole('group', {name: /^Card 2 of/})).toBeVisible();
    await page.getByRole('button', {name: 'Previous card'}).click();
    await expect(page.getByRole('group', {name: /^Card 1 of/})).toBeVisible();

    // The share image is made in the browser; with names hidden.
    await page.getByLabel('Hide names on shared images').check();
    const [download] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', {name: 'Share this card'}).click()]);
    expect(download.suggestedFilename()).toBe(`wrapped-${year}-1.png`);

    // The private link only opens for the couple.
    await page.getByRole('button', {name: 'Copy private link'}).click();
    await expect(page.getByText('Link copied. Only you and your partner can open it.')).toBeVisible();
    const outsider = await createVerifiedUser(request, 'wrapc');
    const denied = await request.get(`${API}/wrapped/couple?year=${year}`, {headers: {Authorization: `Bearer ${outsider.token}`}});
    expect(denied.status()).toBe(404);
    const bobs = await request.get(`${API}/wrapped/couple?year=${year}`, {headers: {Authorization: `Bearer ${bob.token}`}});
    expect((await bobs.json()).cards[0].data.films).toBe(1);

    await ctx.close();
});
