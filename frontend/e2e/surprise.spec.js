// F-14: Surprise Me for a couple. Alice and Bob link up through the API; Alice opens "Surprise us" on the Couple
// page, gets the seed film (the e2e catalogue holds only that film) with a reason, and the card offers only
// "Details" and "Another one" (R-09).
// axe scans the dialog with a result in it.
import {expect, test} from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import {API, createVerifiedUser, loginViaUi, SEED_MOVIE} from './helpers.js';

const TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'best-practice'];

test.use({reducedMotion: 'reduce'});

async function link(request, alice, bob) {
    const invite = await request.post(`${API}/couple/invite?username=${bob.username}`,
        {headers: {Authorization: `Bearer ${alice.token}`}});
    expect(invite.ok()).toBeTruthy();
    const invites = await (await request.get(`${API}/couple/invites`, {headers: {Authorization: `Bearer ${bob.token}`}})).json();
    const accept = await request.post(`${API}/couple/accept/${invites[0].id}`, {headers: {Authorization: `Bearer ${bob.token}`}});
    expect(accept.ok()).toBeTruthy();
}

test('a couple gets one film for both, with Details and Another one', async ({page, request}) => {
    const alice = await createVerifiedUser(request, 'surpa');
    const bob = await createVerifiedUser(request, 'surpb');
    await link(request, alice, bob);

    await loginViaUi(page, alice.email);
    await page.goto('/couple');
    await page.getByRole('button', {name: 'Surprise us'}).click();
    const dialog = page.getByRole('dialog', {name: 'Surprise me'});
    await expect(dialog.getByLabel('Who is watching?')).toHaveValue('COUPLE');
    await dialog.getByRole('button', {name: 'Surprise us'}).click();

    const film = dialog.getByRole('article');
    await expect(film.getByRole('heading', {name: new RegExp(SEED_MOVIE.title)})).toBeVisible();
    await expect(film.getByText(/A crowd favourite/)).toBeVisible();
    // A free couple: the pick used Alice's taste only, and the dialog says which plan blends both.
    await expect(film.getByText(/Duo blends both your tastes/)).toBeVisible();

    await page.waitForLoadState('networkidle');
    await page.waitForFunction(() => document.getAnimations().every((a) => a.playState !== 'running'));
    const {violations} = await new AxeBuilder({page}).include('[role="dialog"]').withTags(TAGS).analyze();
    expect(violations.map((v) => `${v.impact} ${v.id}`)).toEqual([]);

    // R-09: the result card offers only Details and Another one.
    await expect(film.getByRole('button', {name: 'Details'})).toBeVisible();
    await expect(film.getByRole('button', {name: 'Another one'})).toBeVisible();
    await expect(film.getByRole('button', {name: 'Add to shared list'})).toHaveCount(0);
    await expect(film.getByRole('button', {name: 'Start a live swipe with this'})).toHaveCount(0);
});
