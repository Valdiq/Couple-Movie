// F-04: import from IMDb end to end. A made-up IMDb ratings CSV with the seed film (matched by IMDb id) and one
// unknown film; the preview, the confirm and the Favorites page are checked, and axe scans the preview state.
import {expect, test} from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import {createVerifiedUser, loginViaUi, SEED_MOVIE} from './helpers.js';

test.use({reducedMotion: 'reduce'});

const CSV = [
    'Const,Your Rating,Date Rated,Title,URL,Title Type,Year',
    `${SEED_MOVIE.id},8,2024-01-01,"${SEED_MOVIE.title}",https://example.com,Movie,2024`,
    'tt9900999,6,2024-01-02,A Film Nobody Has,https://example.com,Movie,1950',
].join('\n');

test('a user imports IMDb ratings and finds them in favourites', async ({page, request}) => {
    const user = await createVerifiedUser(request, 'importer');
    await loginViaUi(page, user.email);
    await page.goto('/Import');

    await page.getByLabel('Export file').setInputFiles({name: 'ratings.csv', mimeType: 'text/csv', buffer: Buffer.from(CSV)});
    await page.getByRole('button', {name: 'Check the file'}).click();
    await expect(page.getByRole('heading', {name: 'What we found'})).toBeVisible();
    await expect(page.getByRole('note')).toContainText('Your free plan keeps up to');

    await page.waitForFunction(() => document.getAnimations().every((a) => a.playState !== 'running'));
    const {violations} = await new AxeBuilder({page})
        .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'best-practice']).analyze();
    expect(violations.map((v) => `${v.impact} ${v.id}`)).toEqual([]);

    await page.getByRole('button', {name: 'Import', exact: true}).click();
    await expect(page.getByRole('heading', {name: 'Import finished'})).toBeVisible();

    await page.getByRole('link', {name: 'Open my favorites'}).click();
    await expect(page.getByText(SEED_MOVIE.title).first()).toBeVisible();
});
