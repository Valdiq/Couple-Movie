// F-06: a linked couple sees the free taste match on the Couple page, locked insights invite to Duo, and Duo shows
// the insights. The panel passes the axe gate in both states.
import {expect, test} from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import {createVerifiedUser, loginViaUi, sql} from './helpers.js';

const TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'best-practice'];

test.use({reducedMotion: 'reduce'});

async function expectPanelAccessible(page) {
    await page.waitForLoadState('networkidle');
    await page.waitForFunction(() => document.getAnimations().every((a) => a.playState !== 'running'));
    const {violations} = await new AxeBuilder({page}).include('section[aria-labelledby="taste-title"]')
        .withTags(TAGS).analyze();
    expect(violations.map((v) => `${v.impact} ${v.id}`)).toEqual([]);
}

test('a couple sees their taste match, and Duo unlocks the insights', async ({page, request}) => {
    const alice = await createVerifiedUser(request, 'tastea');
    const bob = await createVerifiedUser(request, 'tasteb');
    const tag = Date.now().toString(36);
    // Link the two, and give both five 1990s thrillers they loved plus one film only Bob loved. The films stay out
    // of the movies table (the suite's catalogue holds only the seed film); favourites carry title, year and genre.
    sql(`UPDATE users a SET partner_id = b.id FROM users b
          WHERE (a.email, b.email) IN (('${alice.email}', '${bob.email}'), ('${bob.email}', '${alice.email}'));
         INSERT INTO user_favorites (user_id, imdb_id, title, year_val, genre, watch_status, user_rating, created_at)
         SELECT u.id, 'tt8' || '${tag}' || n, 'Night Shift ' || n, '1996', 'Thriller', 'WATCHED', 4.5, now()
           FROM users u, generate_series(1, 5) n WHERE u.email IN ('${alice.email}', '${bob.email}');
         INSERT INTO user_favorites (user_id, imdb_id, title, year_val, genre, watch_status, user_rating, created_at)
         SELECT id, 'tt8' || '${tag}' || 6, 'Night Shift 6', '1996', 'Thriller', 'WATCHED', 5, now() FROM users WHERE email = '${bob.email}';`);

    await loginViaUi(page, alice.email);
    await page.goto('/couple');
    const panel = page.getByRole('region', {name: 'Taste match'});
    await expect(panel.getByRole('img', {name: /^\d{1,3}% taste match$/})).toBeVisible();
    await expect(panel.getByText('You both love Thriller films.')).toBeVisible();
    await expect(panel.getByRole('link', {name: 'Unlock with Duo'})).toBeVisible();
    await expect(panel.getByText(/Bridge films: 1/)).toBeVisible();
    await expectPanelAccessible(page);

    sql(`UPDATE users SET subscription_plan = 'DUO' WHERE email = '${bob.email}';`);
    await page.reload();
    await expect(panel.getByRole('heading', {name: 'Taste insights'})).toBeVisible();
    await expect(panel.getByText('Night Shift 6 (1996)')).toBeVisible();
    await expect(panel.getByRole('link', {name: 'Unlock with Duo'})).toHaveCount(0);
    await expectPanelAccessible(page);
});
