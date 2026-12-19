// F-09: recommendations that learn from skips. Recommendations need the AI features, which are off in the e2e
// environment, so the list itself is stubbed with the seed film; everything after that is real: "Not for me" stores a
// skip, undo removes it, a hidden film stays out of Surprise Me, and the Profile panel shows and resets what was
// learnt. axe scans the panel.
import {expect, test} from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import {createVerifiedUser, loginViaUi, SEED_MOVIE} from './helpers.js';

const TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'best-practice'];

test.use({reducedMotion: 'reduce'});

async function surpriseMe(page) {
    await page.goto('/');
    await page.getByRole('button', {name: /Surprise Me/}).filter({visible: true}).first().click();
    const dialog = page.getByRole('dialog', {name: 'Surprise me'});
    await dialog.getByLabel('Who is watching?').selectOption('ME');
    await dialog.getByRole('button', {name: 'Surprise me', exact: true}).click();
    return dialog;
}

test('"Not for me" hides a recommendation with undo, and Profile resets what was learnt', async ({page, request}) => {
    const alice = await createVerifiedUser(request, 'skipa');
    await page.route('**/movies/recommendations', (route) => route.fulfill({
        json: {
            groups: [{reason: 'Because you loved Amélie', seedTitle: 'Amélie',
                movies: [{imdbId: SEED_MOVIE.id, title: SEED_MOVIE.title, year: '2024', genre: 'Drama, Romance', poster: ''}]}],
        },
    }));
    await loginViaUi(page, alice.email);
    await page.goto('/');

    await page.getByRole('button', {name: `Not for me: ${SEED_MOVIE.title}`}).click();
    await expect(page.getByText(`Got it. Fewer films like ${SEED_MOVIE.title}.`)).toBeVisible();
    await page.getByRole('button', {name: `Undo: show ${SEED_MOVIE.title} again`}).click();
    await page.getByRole('button', {name: `Not for me: ${SEED_MOVIE.title}`}).click();
    await expect(page.getByRole('button', {name: `Undo: show ${SEED_MOVIE.title} again`})).toBeVisible();

    // The only film in the catalogue is hidden for Alice now.
    let dialog = await surpriseMe(page);
    await expect(dialog.getByText('Nothing fits all of that')).toBeVisible();

    await page.goto('/profile');
    const panel = page.getByRole('region', {name: "What you've taught us"});
    await expect(panel.getByText('Learning from 1 skip in the last 6 months')).toBeVisible();
    await expect(panel.getByText('1 film marked Not for me')).toBeVisible();
    await page.waitForLoadState('networkidle');
    const {violations} = await new AxeBuilder({page}).include('[aria-labelledby="taught-title"]').withTags(TAGS).analyze();
    expect(violations.map((v) => `${v.impact} ${v.id}`)).toEqual([]);

    await panel.getByRole('button', {name: "Reset what you've taught us"}).click();
    await panel.getByRole('button', {name: 'Yes, reset'}).click();
    await expect(panel.getByRole('status')).toContainText('Your recommendations start fresh');
    await expect(panel.getByText('Learning from 0 skips in the last 6 months')).toBeVisible();

    dialog = await surpriseMe(page);
    await expect(dialog.getByRole('article').getByRole('heading', {name: new RegExp(SEED_MOVIE.title)})).toBeVisible();
});
