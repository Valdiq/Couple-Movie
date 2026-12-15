// Register -> verify email -> login -> logout, all through the UI (IMP-09).
import {expect, test} from '@playwright/test';
import {API, loginViaUi, newIdentity, PASSWORD, verifyTokenFor} from './helpers.js';

test('a new user registers, verifies the email, signs in and signs out', async ({page, request}) => {
    const who = newIdentity('reg');

    await page.goto('/register');
    await page.getByLabel('First Name').fill(who.firstName);
    await page.getByLabel('Last Name').fill(who.lastName);
    await page.getByLabel('Username').fill(who.username);
    await page.getByLabel('Email').fill(who.email);
    await page.getByLabel('Password').fill(PASSWORD);
    await page.getByRole('button', {name: 'Register', exact: true}).click();
    await expect(page).toHaveURL(/\/login\?registered=1/);

    // Unverified accounts cannot sign in yet.
    const early = await request.post(`${API}/auth/authenticate`, {data: {email: who.email, password: PASSWORD}});
    expect(early.status()).toBe(403);

    await page.goto(`/verify-email?token=${verifyTokenFor(who.email)}`);
    await expect(page.getByRole('heading', {name: 'Email Verified!'})).toBeVisible();

    await loginViaUi(page, who.email);
    const token = await page.evaluate(() => localStorage.getItem('jwt'));
    expect(token).toBeTruthy();

    await page.goto('/profile');
    await page.getByRole('button', {name: 'Logout'}).click();
    await expect(page).toHaveURL(/\/login/);
    expect(await page.evaluate(() => localStorage.getItem('jwt'))).toBeNull();

    // The server revoked the old token too.
    const me = await request.get(`${API}/auth/me`, {headers: {Authorization: `Bearer ${token}`}});
    expect(me.status()).toBe(401);
});
