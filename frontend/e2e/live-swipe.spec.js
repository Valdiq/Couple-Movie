// F-02: a live swipe session on two phones. Alice and Bob link up through the API, Alice starts a session, Bob finds
// and joins it in his own browser, both swipe right on the same film (the e2e catalogue holds only the seed film),
// and both see the match: Bob from his own swipe, Alice through the event stream. axe scans the session page.
import {expect, test} from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import {API, createVerifiedUser, loginViaUi, SEED_MOVIE} from './helpers.js';

const TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'best-practice'];

async function link(request, alice, bob) {
    const invite = await request.post(`${API}/couple/invite?username=${bob.username}`,
        {headers: {Authorization: `Bearer ${alice.token}`}});
    expect(invite.ok()).toBeTruthy();
    const invites = await (await request.get(`${API}/couple/invites`, {headers: {Authorization: `Bearer ${bob.token}`}})).json();
    const accept = await request.post(`${API}/couple/accept/${invites[0].id}`, {headers: {Authorization: `Bearer ${bob.token}`}});
    expect(accept.ok()).toBeTruthy();
}

test('two partners swipe on their own phones and both see the match', async ({browser, request}) => {
    const alice = await createVerifiedUser(request, 'swipea');
    const bob = await createVerifiedUser(request, 'swipeb');
    await link(request, alice, bob);

    const phone = {viewport: {width: 390, height: 844}, reducedMotion: 'reduce'};
    const aliceCtx = await browser.newContext(phone);
    const bobCtx = await browser.newContext(phone);
    const a = await aliceCtx.newPage();
    const b = await bobCtx.newPage();

    await loginViaUi(a, alice.email);
    await a.goto('/Swipe');
    await expect(a.getByRole('heading', {name: 'Swipe together'})).toBeVisible();
    await a.getByRole('button', {name: 'Start swiping'}).click();
    await a.waitForURL(/session=/);
    await expect(a.getByRole('heading', {name: 'Live swipe'})).toBeVisible();

    // Bob sees Alice's session in his lobby and joins it.
    await loginViaUi(b, bob.email);
    await b.goto('/Swipe');
    await b.getByRole('link', {name: 'Join'}).click();
    await b.waitForURL(/session=/);
    // Alice's phone learns that Bob joined through the event stream.
    await expect(a.getByText('Waiting for others to join', {exact: false})).toHaveCount(0);

    await a.getByRole('button', {name: `Would watch ${SEED_MOVIE.title}`}).click();
    await expect(a.getByText('You\'ve swiped every card.', {exact: false})).toBeVisible();
    await b.getByRole('button', {name: `Would watch ${SEED_MOVIE.title}`}).click();

    // Both phones show the match: Bob from his swipe, Alice through the live event stream.
    for (const page of [a, b]) {
        await expect(page.getByRole('heading', {name: 'It\'s a match!'})).toBeVisible();
        await expect(page.getByRole('alertdialog')).toContainText(SEED_MOVIE.title);
    }

    await a.waitForFunction(() => document.getAnimations().every((x) => x.playState !== 'running'));
    await expect(a.locator('h1')).toHaveCount(1);
    const {violations} = await new AxeBuilder({page: a}).withTags(TAGS).analyze();
    expect(violations.map((v) => `${v.impact} ${v.id}: ${v.nodes.slice(0, 3).map((n) => n.target.join(' ')).join(' | ')}`)).toEqual([]);

    // One tap puts it on the shared list.
    await b.getByRole('alertdialog').getByRole('button', {name: 'Add to our list'}).click();
    await expect(b.getByRole('alertdialog').getByRole('button', {name: 'On the list'})).toBeVisible();

    // The film's own page knows it at once: opened from the couple page, inside the app, without a reload.
    await b.getByRole('alertdialog').getByRole('button', {name: 'Keep swiping'}).click();
    await b.getByRole('link', {name: 'Together'}).click();
    await b.getByRole('main').getByText(SEED_MOVIE.title).first().click();
    await expect(b.getByRole('dialog').getByRole('button', {name: 'In Couple List'})).toBeVisible();

    await aliceCtx.close();
    await bobCtx.close();
});
