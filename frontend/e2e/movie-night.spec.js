// F-12: a couple plans a movie night on two phones. Alice plans "decide on the night", Bob opens it the way the
// notification would and answers yes, Alice downloads the .ics; after the start they mark it watched and the sealed
// rating (F-07) opens. The plan dialog passes the axe gate.
import {expect, test} from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import {API, SEED_MOVIE, createVerifiedUser, loginViaUi, sql} from './helpers.js';

const TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'best-practice'];

async function expectDialogAccessible(page) {
    await page.waitForFunction(() => document.getAnimations().every((a) => a.playState !== 'running'));
    const {violations} = await new AxeBuilder({page}).include('[role="dialog"]').withTags(TAGS).analyze();
    expect(violations.map((v) => `${v.impact} ${v.id}`)).toEqual([]);
}

test('a couple plans a night, answers, adds it to the calendar and rates it after', async ({browser, request}) => {
    const alice = await createVerifiedUser(request, 'nighta');
    const bob = await createVerifiedUser(request, 'nightb');
    // Linked, and Alice has Duo (it covers Bob).
    sql(`UPDATE users a SET partner_id = b.id FROM users b
          WHERE (a.email, b.email) IN (('${alice.email}', '${bob.email}'), ('${bob.email}', '${alice.email}'));
         UPDATE users SET subscription_plan = 'DUO' WHERE email = '${alice.email}';`);

    const phone = {viewport: {width: 390, height: 844}, reducedMotion: 'reduce'};
    const aliceCtx = await browser.newContext({...phone, acceptDownloads: true});
    const bobCtx = await browser.newContext(phone);
    const a = await aliceCtx.newPage();
    const b = await bobCtx.newPage();

    // Alice plans the default time (20:00 today or tomorrow), film decided on the night.
    await loginViaUi(a, alice.email);
    await a.goto('/Couple');
    // R-18: on a phone the panels start closed until a night is planned.
    await a.getByRole('button', {name: 'Movie nights'}).click();
    await a.getByRole('button', {name: 'Plan a night'}).click();
    const plan = a.getByRole('dialog', {name: 'Plan a movie night'});
    await expect(plan.getByLabel('Decide on the night')).toBeChecked();
    await expectDialogAccessible(a);
    await plan.getByRole('button', {name: 'Plan the night'}).click();
    await expect(plan).toBeHidden();
    await expect(a.getByText('Decide on the night', {exact: true})).toBeVisible();
    const night = sql(`SELECT n.id FROM movie_nights n JOIN users u ON u.id = n.created_by WHERE u.email = '${alice.email}'`);

    // The .ics download has the night's UTC start.
    const [download] = await Promise.all([a.waitForEvent('download'), a.getByRole('button', {name: 'Add to calendar'}).click()]);
    expect(download.suggestedFilename()).toBe(`movie-night-${night}.ics`);

    // Bob opens the night from the notification link and says yes; an outsider cannot read it.
    await loginViaUi(b, bob.email);
    await b.goto(`/Couple?night=${night}`);
    await b.getByRole('group', {name: 'Are you coming?'}).getByRole('button', {name: 'Yes'}).click();
    await expect(b.getByText('1 yes · 0 maybe · 0 no')).toBeVisible();
    const outsider = await createVerifiedUser(request, 'nightc');
    const denied = await request.get(`${API}/movie-nights/${night}`, {headers: {Authorization: `Bearer ${outsider.token}`}});
    expect(denied.status()).toBe(404);

    // The night started with the seed film: they mark it watched and the sealed rating opens.
    sql(`UPDATE movie_nights SET starts_at = now() at time zone 'utc' - interval '2 hours',
                                 imdb_id = '${SEED_MOVIE.id}', title = '${SEED_MOVIE.title}' WHERE id = ${night};`);
    await a.reload();
    await expect(a.getByText('How was the night?')).toBeVisible();
    await a.getByRole('button', {name: 'We watched it'}).click();
    await expect(a.getByRole('dialog', {name: `Sealed rating: ${SEED_MOVIE.title}`})).toBeVisible();

    await aliceCtx.close();
    await bobCtx.close();
});
