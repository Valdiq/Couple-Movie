// F-01: a guest invite link. Alice (signed in, single) creates a link to her starter deck; Sam opens it in another
// browser without an account, types only a name and swipes. Both like the seed film, both see the match, axe scans the
// guest's page. Sam then signs up from the invite, verifies, signs in, and the app claims the guest pass: Sam's
// swipes move to the new account and Sam and Alice become partners.
import {expect, test} from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import {API, createVerifiedUser, loginViaUi, newIdentity, PASSWORD, SEED_MOVIE, verifyTokenFor} from './helpers.js';

const TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'best-practice'];

test('a guest swipes with a signed-in user to a match, then signs up and keeps it', async ({browser, request}) => {
    const alice = await createVerifiedUser(request, 'invitea');
    const phone = {viewport: {width: 390, height: 844}, reducedMotion: 'reduce'};
    const aliceCtx = await browser.newContext(phone);
    const samCtx = await browser.newContext(phone);
    const a = await aliceCtx.newPage();
    const s = await samCtx.newPage();

    await loginViaUi(a, alice.email);
    await a.goto('/Swipe');
    await a.getByRole('button', {name: 'Create invite link'}).click();
    const link = await a.getByLabel('Invite link').inputValue();
    expect(link).toMatch(/\/invite#[A-Za-z0-9_-]{43}$/);
    await a.getByRole('link', {name: 'Open the session'}).click();
    await a.waitForURL(/session=/);

    // Sam has no account: a name is all it takes.
    await s.goto(new URL(link).pathname + new URL(link).hash);
    await expect(s.getByRole('heading', {name: `${alice.firstName} invited you to swipe films`})).toBeVisible();
    const form = await new AxeBuilder({page: s}).withTags(TAGS).analyze();
    expect(form.violations.map((v) => `${v.impact} ${v.id}`)).toEqual([]);
    await s.getByLabel('Your name').fill('Sam');
    await s.getByRole('button', {name: 'Join as a guest'}).click();
    await expect(s.getByText('(guest)')).toBeVisible();
    // Alice's phone learns through the event stream that Sam joined.
    await expect(a.getByRole('listitem').filter({hasText: 'Sam'})).toBeVisible();

    await a.getByRole('button', {name: `Would watch ${SEED_MOVIE.title}`}).click();
    await s.getByRole('button', {name: `Would watch ${SEED_MOVIE.title}`}).click();
    for (const page of [a, s]) {
        await expect(page.getByRole('heading', {name: 'It\'s a match!'})).toBeVisible();
        await expect(page.getByRole('alertdialog')).toContainText(SEED_MOVIE.title);
    }

    await s.waitForFunction(() => document.getAnimations().every((x) => x.playState !== 'running'));
    await expect(s.locator('h1')).toHaveCount(1);
    const {violations} = await new AxeBuilder({page: s}).withTags(TAGS).analyze();
    expect(violations.map((v) => `${v.impact} ${v.id}: ${v.nodes.slice(0, 3).map((n) => n.target.join(' ')).join(' | ')}`)).toEqual([]);

    // Sam signs up from the invite, verifies the email and signs in: the guest pass is claimed.
    const sam = newIdentity('invitesam');
    await s.getByRole('button', {name: 'Keep swiping'}).click();
    await s.getByRole('link', {name: 'Sign up with email'}).click();
    await s.getByLabel('First Name').fill(sam.firstName);
    await s.getByLabel('Last Name').fill(sam.lastName);
    await s.getByLabel('Username').fill(sam.username);
    await s.getByLabel('Email').fill(sam.email);
    await s.getByLabel('Password').fill(PASSWORD);
    await s.getByRole('button', {name: 'Register', exact: true}).click();
    await expect(s).toHaveURL(/\/login\?registered=1/);
    const verify = await request.post(`${API}/auth/verify-email`, {data: {token: verifyTokenFor(sam.email)}});
    expect(verify.ok()).toBeTruthy();
    await loginViaUi(s, sam.email);

    await s.waitForURL(/\/Swipe\?session=/i);
    await expect(s.getByRole('heading', {name: 'Live swipe'})).toBeVisible();
    // Sam's guest swipe is now Sam's own: the film is answered and the match is there.
    await expect(s.getByText('You\'ve swiped every card.', {exact: false})).toBeVisible();
    await expect(s.getByRole('heading', {name: 'Matches'})).toBeVisible();
    expect(await s.evaluate(() => localStorage.getItem('cm_guest_invite'))).toBeNull();

    const token = await s.evaluate(() => localStorage.getItem('jwt'));
    const me = await (await request.get(`${API}/auth/me`, {headers: {Authorization: `Bearer ${token}`}})).json();
    const aliceMe = await (await request.get(`${API}/auth/me`, {headers: {Authorization: `Bearer ${alice.token}`}})).json();
    expect(me.partner_id ?? me.partnerId).toBe(aliceMe.id);

    await aliceCtx.close();
    await samCtx.close();
});
