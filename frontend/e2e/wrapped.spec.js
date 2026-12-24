// F-08: a couple opens last year's Wrapped (a past year opens any time, so the test does not depend on the date):
// the Couple page links to the Wrapped, the story opens full screen and steps with the keyboard and taps, a card is saved as an image with names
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

    const ctx = await browser.newContext({viewport: {width: 390, height: 844}, hasTouch: true, reducedMotion: 'reduce', acceptDownloads: true,
        permissions: ['clipboard-read', 'clipboard-write']});
    const page = await ctx.newPage();
    await loginViaUi(page, alice.email);
    await page.goto('/Couple');
    await expect(page.getByRole('link', {name: /Wrapped is ready|Look back at/})).toBeVisible();

    await page.goto(`/Wrapped?year=${year}`);
    await expect(page.getByRole('heading', {level: 1, name: 'Your Wrapped'})).toBeVisible();
    await expect(page.getByLabel('Year')).toHaveValue(String(year));
    const axe = async () => {
        await page.waitForFunction(() => document.getAnimations().every((a) => a.playState !== 'running'));
        const {violations} = await new AxeBuilder({page}).withTags(TAGS).analyze();
        expect(violations.map((v) => `${v.impact} ${v.id}`)).toEqual([]);
    };
    await axe();
    await page.getByLabel('Hide names on shared images').check();

    // One partner's Solo is only for them: the couple's Wrapped stays short and offers Duo, which opens it for both.
    const unlock = page.getByRole('main').getByRole('link', {name: 'Unlock with Duo'});
    sql(`UPDATE users SET subscription_plan = 'SOLO' WHERE email = '${alice.email}';`);
    await page.reload();
    await expect(unlock).toHaveAttribute('href', '/Pricing?from=WRAPPED');
    sql(`UPDATE users SET subscription_plan = 'DUO' WHERE email = '${bob.email}';`);
    await page.reload();
    await expect(page.getByRole('button', {name: 'Watch your story'})).toBeVisible();
    await expect(unlock).toHaveCount(0);

    // The story opens full screen, moves with the keyboard and with taps, and says where it is.
    await page.getByRole('button', {name: 'Watch your story'}).click();
    const story = page.getByRole('dialog', {name: 'Your Wrapped'});
    await expect(story.getByRole('heading', {level: 2, name: `Your ${year} together`})).toBeVisible();
    await axe();
    await page.keyboard.press('ArrowRight');
    await expect(story.getByRole('group', {name: /^Card 2 of/})).toBeVisible();
    await page.touchscreen.tap(20, 300);
    await expect(story.getByRole('group', {name: /^Card 1 of/})).toBeVisible();
    await page.touchscreen.tap(370, 300);
    await expect(story.getByRole('group', {name: /^Card 2 of/})).toBeVisible();
    await page.keyboard.press('ArrowLeft');

    // The share image is made in the browser; with names hidden.
    const [download] = await Promise.all([page.waitForEvent('download'), story.getByRole('button', {name: 'Share this card'}).click()]);
    expect(download.suggestedFilename()).toBe(`wrapped-${year}-1.png`);
    await page.keyboard.press('Escape');
    await expect(story).toBeHidden();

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

test('someone on their own opens a short Wrapped from Favorites, and the full one with Solo', async ({browser, request}) => {
    const solo = await createVerifiedUser(request, 'wrapme');
    const year = new Date().getUTCFullYear() - 1;
    sql(`INSERT INTO user_favorites (user_id, imdb_id, title, watch_status, user_rating, created_at, watched_at)
         SELECT id, '${SEED_MOVIE.id}', '${SEED_MOVIE.title}', 'WATCHED', 4.5, '${year}-04-01', '${year}-04-02 21:00'
           FROM users WHERE email = '${solo.email}';`);
    const ctx = await browser.newContext({viewport: {width: 390, height: 844}, reducedMotion: 'reduce'});
    const page = await ctx.newPage();
    await loginViaUi(page, solo.email);
    await page.goto('/Favorites');
    await expect(page.getByRole('link', {name: /own \d+ Wrapped is ready|Look back at your/})).toHaveAttribute('href', /^\/Wrapped\?mine=1&year=\d+$/);

    await page.goto(`/Wrapped?mine=1&year=${year}`);
    await expect(page.getByRole('heading', {level: 1, name: 'Your own Wrapped'})).toBeVisible();
    await expect(page.getByText('This is the short version.')).toBeVisible();
    const {violations} = await new AxeBuilder({page}).withTags(TAGS).analyze();
    expect(violations.map((v) => `${v.impact} ${v.id}`)).toEqual([]);
    await page.getByRole('button', {name: 'Watch your story'}).click();
    const story = page.getByRole('dialog', {name: 'Your own Wrapped'});
    await expect(story.getByRole('heading', {level: 2, name: `Your ${year} in films`})).toBeVisible();

    sql(`UPDATE users SET subscription_plan = 'SOLO' WHERE email = '${solo.email}';`);
    await page.reload();
    await page.getByRole('button', {name: 'Watch your story'}).click();
    for (let i = 0; i < 12 && !(await story.getByText('Your rating: 4.5 ★').isVisible()); i += 1) await page.keyboard.press('ArrowRight');
    await expect(story.getByRole('heading', {level: 2, name: 'Your highest-rated film'})).toBeVisible();
    await ctx.close();
});
