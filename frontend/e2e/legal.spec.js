// IMP-13 (P7.1): the legal pages are public and accessible, linked from the footer, sign-up and pricing, and the
// Profile "Your data" panel exports the account as JSON and deletes it after the email is typed again.
import {expect, test} from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import {readFileSync} from 'node:fs';
import {createVerifiedUser, loginViaUi, PASSWORD, API, sql} from './helpers.js';

const TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'best-practice'];
const PAGES = [['/privacy', 'Privacy policy'], ['/terms', 'Terms of service'], ['/cookies', 'Cookies and storage']];

test.use({reducedMotion: 'reduce'});

async function noViolations(page, label) {
    await page.waitForLoadState('networkidle');
    await page.waitForFunction(() => document.getAnimations().every((a) => a.playState !== 'running'));
    const {violations} = await new AxeBuilder({page}).withTags(TAGS).analyze();
    expect.soft(violations.map((v) => `${v.impact} ${v.id}: ${v.nodes.slice(0, 3).map((n) => n.target.join(' ')).join(' | ')}`),
        `axe violations on ${label}`).toEqual([]);
}

for (const [path, title] of PAGES) {
    test(`legal page ${path} is public and accessible`, async ({page}) => {
        await page.goto(path);
        await expect(page.getByRole('heading', {level: 1, name: title})).toBeVisible();
        await expect(page.getByRole('article').getByRole('heading', {level: 2}).nth(1)).toBeVisible();
        await expect(page.getByText(/TO CONFIRM|Draft/)).toHaveCount(0);
        await noViolations(page, path);
    });
}

test('sign-up and pricing link to the terms and privacy policy, the footer to every legal page', async ({page}) => {
    await page.goto('/register');
    await page.getByRole('main').getByRole('link', {name: 'Terms of service'}).click();
    await expect(page).toHaveURL(/\/terms$/);
    const footer = page.getByRole('contentinfo').getByRole('navigation', {name: 'Legal'});
    await expect(footer.getByRole('link')).toHaveCount(3);
    await expect(page.getByRole('contentinfo')).not.toContainText('TMDB');
    await page.goto('/Pricing');
    await expect(page.getByRole('main').getByRole('link', {name: 'Privacy policy'})).toHaveAttribute('href', '/privacy');
});

test('the old Data sources page opens the Terms, whose Credits carry the TMDB notice (R-25)', async ({page}) => {
    await page.goto('/data-sources');
    await expect(page).toHaveURL(/\/terms$/);
    await expect(page.getByRole('heading', {level: 2, name: 'Credits'})).toBeVisible();
    await expect(page.getByText('This product uses the TMDB API but is not endorsed or certified by TMDB.')).toBeVisible();
});

test('Profile exports the account data and deletes the account after confirmation', async ({page, request}) => {
    const sam = await createVerifiedUser(request, 'gdpr');
    await loginViaUi(page, sam.email);
    await page.goto('/Profile');
    const panel = page.getByRole('region', {name: 'Your data'});

    const download = page.waitForEvent('download');
    await panel.getByRole('button', {name: 'Download my data'}).click();
    const file = JSON.parse(readFileSync(await (await download).path(), 'utf8'));
    expect(file.format).toBe('couple-movie-export');
    expect(file.data['users.id'][0].email).toBe(sam.email);
    expect(JSON.stringify(file)).not.toContain('"password"');

    await panel.getByRole('button', {name: 'Delete my account'}).click();
    const dialog = page.getByRole('alertdialog', {name: 'Delete your account?'});
    await noViolations(page, 'delete dialog');
    // The window covers the whole page and nothing is painted over it.
    expect(await dialog.evaluate((el) => {
        const r = el.getBoundingClientRect();
        const outside = el.parentElement.getBoundingClientRect();
        return {
            onTop: [r.top + 4, (r.top + r.bottom) / 2, r.bottom - 4]
                .every((y) => el.contains(document.elementFromPoint((r.left + r.right) / 2, y))),
            fullPage: outside.top <= 0 && outside.height >= window.innerHeight,
        };
    })).toEqual({onTop: true, fullPage: true});
    const confirm = dialog.getByRole('button', {name: 'Delete for good'});
    await expect(confirm).toBeDisabled();
    await dialog.getByLabel(/Type your email/).fill(sam.email);
    await confirm.click();

    await page.waitForURL((url) => !url.pathname.startsWith('/Profile'));
    expect(sql(`SELECT count(*) FROM users WHERE email = '${sam.email}';`)).toBe('0');
    const login = await request.post(`${API}/auth/authenticate`, {data: {email: sam.email, password: PASSWORD}});
    expect(login.ok()).toBeFalsy();
});
