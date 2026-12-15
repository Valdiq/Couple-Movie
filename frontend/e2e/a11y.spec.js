// Accessibility gate (IMP-12, P5.1; findings UX-01..UX-04). axe-core scans each main page for WCAG 2.1 A/AA
// and best-practice rules (button and link names, labels, contrast, one h1, heading order, landmarks).
// Any violation fails the run. Pages are scanned with reduced motion, so entrance animations
// do not leave half-faded text that axe would misread as low contrast.
import {expect, test} from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import {createVerifiedUser, loginViaUi, SEED_MOVIE} from './helpers.js';

const TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'best-practice'];

test.use({reducedMotion: 'reduce'});

/** Waits until no animation is running (Framer Motion still fades opacity under reduced motion). */
async function settled(page) {
    await page.waitForFunction(() => document.getAnimations().every((a) => a.playState !== 'running'));
}

async function expectNoViolations(page, label) {
    // Wait for loading spinners to go away and data to render.
    await page.waitForLoadState('networkidle');
    await settled(page);
    await expect.soft(page.locator('h1'), `one h1 on ${label}`).toHaveCount(1);
    const {violations} = await new AxeBuilder({page}).withTags(TAGS).analyze();
    const summary = violations.map((v) => `${v.impact} ${v.id}: ${v.nodes.slice(0, 3).map((n) => n.target.join(' ')).join(' | ')}`);
    expect.soft(summary, `axe violations on ${label}`).toEqual([]);
}

/** Elements whose transform is not the identity: a snapshot that changes over time means something moves. */
async function transformedElements(page) {
    return page.evaluate(() => [...document.querySelectorAll('body *')]
        .map((e) => getComputedStyle(e).transform)
        .filter((t) => t && t !== 'none' && t !== 'matrix(1, 0, 0, 1, 0, 0)').join('|'));
}

const PUBLIC_PAGES = ['/Welcome', '/login', '/register', '/forgot-password', '/Pricing', '/Search', '/Trending'];
const PRIVATE_PAGES = ['/', '/Favorites', '/Couple', '/Group', '/Profile', '/Pricing', '/Search', '/Import', '/Swipe'];

for (const path of PUBLIC_PAGES) {
    test(`public page ${path} has no axe violations`, async ({page}) => {
        await page.goto(path);
        await expectNoViolations(page, path);
    });
}

test('signed-in pages have no axe violations', async ({page, request}) => {
    test.setTimeout(120_000);
    const user = await createVerifiedUser(request, 'access');
    await loginViaUi(page, user.email);
    for (const path of PRIVATE_PAGES) {
        await page.goto(path);
        await expectNoViolations(page, path);
    }
});

test('the film details dialog has no axe violations', async ({page, request}) => {
    const user = await createVerifiedUser(request, 'dialogue');
    await loginViaUi(page, user.email);
    await page.goto('/');
    await page.getByRole('button', {name: /Surprise Me/}).filter({visible: true}).first().click();
    const dialog = page.getByRole('dialog');
    await expect(dialog.getByRole('heading', {name: SEED_MOVIE.title})).toBeVisible();
    await expect(dialog.getByRole('button', {name: 'Close'})).toBeFocused();
    await page.waitForLoadState('networkidle');
    await settled(page);
    const {violations} = await new AxeBuilder({page}).include('[role="dialog"]').withTags(TAGS).analyze();
    expect(violations.map((v) => `${v.impact} ${v.id}: ${v.nodes.slice(0, 3).map((n) => n.target.join(' ')).join(' | ')}`)).toEqual([]);
    await page.keyboard.press('Escape');
    await expect(dialog).toHaveCount(0);
});

test('reduced motion: no moving entrances, no looping CSS animations', async ({page}) => {
    for (const path of ['/Welcome', '/Pricing']) {
        await page.goto(path);
        await expect(page.locator('h1')).toBeVisible();
        // With full motion the entrances take 0.5-0.8 s; with reduced motion they jump to the end in one frame.
        await page.waitForTimeout(150);
        const early = await transformedElements(page);
        await page.waitForTimeout(1500);
        expect(early, `${path}: elements still moved after load`).toBe(await transformedElements(page));
    }
    // Tailwind loops (skeleton pulse, spinner) are cut to a single near-instant run.
    const count = await page.evaluate(() => {
        const el = Object.assign(document.createElement('div'), {className: 'animate-pulse'});
        document.body.append(el);
        return getComputedStyle(el).animationIterationCount;
    });
    expect(count).toBe('1');
});

test('the document declares its language', async ({page}) => {
    await page.goto('/Welcome');
    await expect(page.locator('html')).toHaveAttribute('lang', /^[a-z]{2}/);
});
