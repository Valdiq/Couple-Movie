// P5.2: the interface follows the browser language, the switcher changes and remembers it, and the translated
// page passes the same axe gate as the English one.
import {expect, test} from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';

test.use({locale: 'pl-PL', reducedMotion: 'reduce'});

test('browser language, switcher, persistence and axe in another language', async ({page}) => {
    await page.goto('/Search');
    await expect(page.locator('html')).toHaveAttribute('lang', 'pl');
    await expect(page.getByRole('heading', {level: 1})).toContainText('Znajdź');

    // R-06: the switcher is the styled Select (a combobox button and a listbox), not a native select.
    await page.getByLabel('Język').first().click();
    await page.getByRole('option', {name: 'Español'}).click();
    await expect(page.getByRole('heading', {level: 1})).toContainText('Encuentra');
    await page.reload();
    await expect(page.locator('html')).toHaveAttribute('lang', 'es');
    await expect(page.getByRole('heading', {level: 1})).toContainText('Encuentra');

    await page.waitForLoadState('networkidle');
    await page.waitForFunction(() => document.getAnimations().every((a) => a.playState !== 'running'));
    const {violations} = await new AxeBuilder({page})
        .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'best-practice']).analyze();
    expect(violations.map((v) => `${v.impact} ${v.id}`)).toEqual([]);
});
