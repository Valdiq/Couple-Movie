// F-07: two partners rate a film they watched, each on their own phone. The first rating stays sealed (the partner
// sees only that it exists), the second reveals both at once, and the reveal dialog passes the axe gate.
import {expect, test} from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import {API, SEED_MOVIE, createVerifiedUser, loginViaUi, sql} from './helpers.js';

const TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'best-practice'];

async function expectDialogAccessible(page) {
    await page.waitForFunction(() => document.getAnimations().every((a) => a.playState !== 'running'));
    const {violations} = await new AxeBuilder({page}).include('[role="dialog"]').withTags(TAGS).analyze();
    expect(violations.map((v) => `${v.impact} ${v.id}`)).toEqual([]);
}

test('both rate in secret and the ratings are revealed together', async ({browser, request}) => {
    const alice = await createVerifiedUser(request, 'seala');
    const bob = await createVerifiedUser(request, 'sealb');
    // Linked, Alice has Duo (it covers Bob), and they watched the seed film from their shared list.
    sql(`UPDATE users a SET partner_id = b.id FROM users b
          WHERE (a.email, b.email) IN (('${alice.email}', '${bob.email}'), ('${bob.email}', '${alice.email}'));
         UPDATE users SET subscription_plan = 'DUO' WHERE email = '${alice.email}';
         INSERT INTO couple_movies (couple_key, imdb_id, title, watch_status, added_by_user_id, user_you_added,
                                    partner_added, created_at)
         SELECT least(a.id, b.id) || ':' || greatest(a.id, b.id), '${SEED_MOVIE.id}', '${SEED_MOVIE.title}', 'WATCHED',
                a.id, true, true, now()
           FROM users a, users b WHERE a.email = '${alice.email}' AND b.email = '${bob.email}';`);

    const phone = {viewport: {width: 390, height: 844}, reducedMotion: 'reduce'};
    const aliceCtx = await browser.newContext(phone);
    const bobCtx = await browser.newContext(phone);
    const a = await aliceCtx.newPage();
    const b = await bobCtx.newPage();
    const dialogName = `Sealed rating: ${SEED_MOVIE.title}`;

    // Alice opens the film the way a notification would and seals 4 stars with a note.
    await loginViaUi(a, alice.email);
    await a.goto(`/Couple?sealed=${SEED_MOVIE.id}`);
    const aDialog = a.getByRole('dialog', {name: dialogName});
    await expect(aDialog).toBeVisible();
    await aDialog.getByRole('button', {name: 'Rate 4 out of 5'}).click();
    await aDialog.getByLabel('One line about it (optional)').fill('The lantern scene got me');
    await aDialog.getByRole('button', {name: 'Seal my rating'}).click();
    await expect(aDialog.getByText('Your sealed rating: 4 ★')).toBeVisible();
    await expect(aDialog.getByText('Waiting…')).toBeVisible();

    // Bob sees that Alice sealed, never her value or note, on screen or in the API.
    const api = await request.get(`${API}/sealed-ratings/couple`, {headers: {Authorization: `Bearer ${bob.token}`}});
    const view = await api.json();
    const hers = view.rounds[0].people.find((p) => !p.me);
    expect(hers).toMatchObject({sealed: true, rating: null, note: null});
    expect(JSON.stringify(view)).not.toContain('lantern scene');

    await loginViaUi(b, bob.email);
    await b.goto('/Couple');
    // A watched match shows on the default Matches tab.
    await b.getByRole('button', {name: 'Tester sealed · your turn'}).click();
    const bDialog = b.getByRole('dialog', {name: dialogName});
    await expect(bDialog.getByText('Sealed', {exact: true})).toBeVisible();
    await expect(b.getByText('The lantern scene got me')).toHaveCount(0);
    await expectDialogAccessible(b);

    // Bob's rating completes the round: both are revealed at once.
    await bDialog.getByRole('button', {name: 'Rate 2.5 out of 5'}).click();
    await bDialog.getByRole('button', {name: 'Seal my rating'}).click();
    await expect(bDialog.getByRole('heading', {name: 'The reveal'})).toBeVisible();
    await expect(bDialog.getByRole('img', {name: 'Tester: 4 out of 5 stars'})).toBeVisible();
    await expect(bDialog.getByText('“The lantern scene got me”')).toBeVisible();
    await expect(bDialog.getByText('1.5 ★ apart')).toBeVisible();
    await expectDialogAccessible(b);

    // Alice reopens the film (her card still says waiting); opening it loads the reveal.
    await a.keyboard.press('Escape');
    await a.getByRole('button', {name: 'Sealed · waiting'}).click();
    await expect(aDialog.getByRole('heading', {name: 'The reveal'})).toBeVisible();
    await expect(aDialog.getByRole('img', {name: 'Tester: 2.5 out of 5 stars'})).toBeVisible();
    await expectDialogAccessible(a);

    await aliceCtx.close();
    await bobCtx.close();
});
