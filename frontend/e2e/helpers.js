// Shared helpers for the Playwright suite. Test data is fake; every run uses fresh users.
import {execFileSync} from 'node:child_process';
import {expect} from '@playwright/test';
import {fileURLToPath} from 'node:url';
import path from 'node:path';

export const API = process.env.E2E_API_URL || 'http://localhost:8080/api/v1';
export const PASSWORD = 'e2e-password-123';
export const SEED_MOVIE = {id: 'tt9900001', title: 'Paper Lanterns Over Kyiv'};

const repoRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..');

/** Runs SQL against the e2e database (the compose Postgres) and returns the trimmed output. */
export function sql(query) {
    return execFileSync('docker', ['compose', 'exec', '-T', 'postgres', 'psql', '-U', 'postgres',
        '-d', process.env.E2E_DB || 'couple_movie_e2e', '-tA', '-v', 'ON_ERROR_STOP=1'], {
        cwd: repoRoot, input: query, encoding: 'utf8',
    }).trim();
}

let counter = 0;

/** A unique, valid username (letters and digits) and email for this run. */
export function newIdentity(prefix) {
    const tag = `${Date.now().toString(36)}${(counter++).toString(36)}`;
    return {username: `${prefix}${tag}`, email: `${prefix}${tag}@example.com`, firstName: 'Tester', lastName: prefix.charAt(0).toUpperCase() + prefix.slice(1)};
}

/** The pending email-verification token of a user (mail is not delivered in the e2e environment). */
export function verifyTokenFor(email) {
    const safe = email.replace(/'/g, "''");
    return sql(`SELECT t.token FROM auth_tokens t JOIN users u ON u.id = t.user_id
                WHERE u.email = '${safe}' AND t.type = 'VERIFY_EMAIL' ORDER BY t.id DESC LIMIT 1;`);
}

/** Registers and verifies a user through the API and returns {identity, token}. */
export async function createVerifiedUser(request, prefix) {
    const who = newIdentity(prefix);
    const reg = await request.post(`${API}/auth/register`, {
        data: {firstName: who.firstName, lastName: who.lastName, username: who.username, email: who.email, password: PASSWORD},
    });
    if (!reg.ok()) throw new Error(`register failed: ${reg.status()} ${await reg.text()}`);
    const verify = await request.post(`${API}/auth/verify-email`, {data: {token: verifyTokenFor(who.email)}});
    if (!verify.ok()) throw new Error(`verify failed: ${verify.status()}`);
    const auth = await request.post(`${API}/auth/authenticate`, {data: {email: who.email, password: PASSWORD}});
    if (!auth.ok()) throw new Error(`login failed: ${auth.status()}`);
    return {...who, token: (await auth.json()).token};
}

/** Signs in through the login form and waits until the app has left the login page. */
export async function loginViaUi(page, email) {
    await page.goto('/login');
    await page.getByLabel('Email').fill(email);
    await page.getByLabel('Password', {exact: true}).fill(PASSWORD);
    await page.getByRole('button', {name: 'Login', exact: true}).click();
    await page.waitForURL((url) => !url.pathname.toLowerCase().startsWith('/login'));
}

/**
 * Opens a film's details through Surprise Me on Home, for the caller alone (F-14). The e2e catalogue holds only the
 * seed film, so that is the film, as long as the caller has not saved, rated or skipped it. Returns the details dialog.
 */
export async function openFilmViaSurprise(page) {
    await page.goto('/');
    await page.getByRole('button', {name: /Surprise Me/}).filter({visible: true}).first().click();
    const surprise = page.getByRole('dialog', {name: 'Surprise me'});
    await surprise.getByLabel('Who is watching?').selectOption('ME');
    await surprise.getByRole('button', {name: 'Surprise me', exact: true}).click();
    await surprise.getByRole('button', {name: 'Details'}).click();
    await expect(surprise).toHaveCount(0);
    const dialog = page.getByRole('dialog');
    await expect(dialog.getByRole('heading', {name: SEED_MOVIE.title})).toBeVisible();
    return dialog;
}
