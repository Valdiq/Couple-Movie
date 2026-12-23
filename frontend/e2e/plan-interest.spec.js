// Paid plans without payments: a free limit opens the offer, asking for a plan thanks the person (nothing is charged),
// and the owner sees it on the private statistics page.
import {expect, test} from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import {createVerifiedUser, loginViaUi, openFilmViaSurprise, sql} from './helpers.js';

test.use({reducedMotion: 'reduce'});

async function expectAccessible(page, label) {
    await page.waitForFunction(() => document.getAnimations().every((a) => a.playState !== 'running'));
    const {violations} = await new AxeBuilder({page}).withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'best-practice']).analyze();
    expect.soft(violations.map((v) => `${v.id}: ${v.nodes[0].target.join(' ')}`), `axe violations on ${label}`).toEqual([]);
}

test('a full list leads to the offer, the thanks, a free unlock and the owner\'s statistics', async ({page, browser, request}) => {
    const fan = await createVerifiedUser(request, 'fan');
    const owner = await createVerifiedUser(request, 'owner');
    sql(`UPDATE users SET role = 'ADMIN' WHERE email = '${owner.email}';
         INSERT INTO user_favorites (user_id, imdb_id, title, watch_status, created_at)
         SELECT id, 'tt9900099', 'Placeholder favourite', 'PLAN_TO_WATCH', now() FROM users WHERE email = '${fan.email}';`);

    await loginViaUi(page, fan.email);
    const film = await openFilmViaSurprise(page);
    await film.getByRole('button', {name: 'Add to Favorites'}).click();

    // The offer opens above the film preview.
    const offer = page.getByRole('dialog', {name: 'Your favourites are full'});
    await expect(offer.getByText('The free plan holds up to 1 films.')).toBeVisible();
    await expectAccessible(page, 'the offer');
    await offer.getByRole('button', {name: 'I want Duo for $9.99 a month'}).click();

    const thanks = page.getByRole('dialog', {name: 'Thank you!'});
    await expect(thanks.getByText(/you haven't been charged anything/)).toBeVisible();
    await thanks.getByRole('button', {name: 'Yes, let me know'}).click();
    await expect(thanks.getByText(`We'll write to ${fan.email} when paid plans open.`)).toBeVisible();
    await thanks.getByLabel('What would you like to see in Duo?').fill('Trailers for the two of us');
    await thanks.getByRole('button', {name: 'Send', exact: true}).click();
    await expect(thanks.getByText('Thank you, we got it!')).toBeVisible();
    await thanks.getByRole('button', {name: 'Turn on Duo for free'}).click();
    await expect(thanks.getByText(/^Duo is on until/)).toBeVisible();
    await expectAccessible(page, 'the thanks');
    // Escape closes this window only; the film preview below stays, and the limit is gone.
    await page.keyboard.press('Escape');
    await expect(thanks).toHaveCount(0);
    await expect(film).toBeVisible();
    await film.getByRole('button', {name: 'Add to Favorites'}).click();
    await expect(film.getByRole('button', {name: 'In Favorites'})).toBeVisible();

    await page.goto('/Pricing');
    await expect(page.getByRole('button', {name: /^Free until/})).toBeDisabled();
    // The statistics are not for everyone.
    await page.goto('/Statistics');
    await expect(page.getByRole('heading', {name: 'Page Not Found'})).toBeVisible();

    const ownerPage = await (await browser.newContext({reducedMotion: 'reduce'})).newPage();
    await loginViaUi(ownerPage, owner.email);
    await ownerPage.goto('/Profile');
    await ownerPage.getByRole('link', {name: 'Statistics'}).click();
    await expect(ownerPage.getByRole('heading', {level: 1, name: 'Statistics'})).toBeVisible();
    await expect(ownerPage.getByText('Trailers for the two of us').first()).toBeVisible();
    await expect(ownerPage.getByRole('cell', {name: fan.email})).toBeVisible();
    await expect(ownerPage.getByTestId('tile-pressed')).not.toHaveText('0');
    await expectAccessible(ownerPage, 'the statistics page');
    await ownerPage.context().close();
});
