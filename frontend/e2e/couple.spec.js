// Couple invite/accept, both partners add the same film -> match, favourites and the free limit (IMP-09).
import {expect, test} from '@playwright/test';
import {createVerifiedUser, loginViaUi, SEED_MOVIE, sql} from './helpers.js';

/** Opens the seed film with "Surprise Me" (the e2e database holds only that film). */
async function openSeedFilm(page) {
    await page.goto('/');
    await page.getByRole('button', {name: /Surprise Me/}).filter({visible: true}).first().click();
    // The details modal is not a role="dialog"; its title is the only level-2 heading with the film's name.
    await expect(page.getByRole('heading', {name: SEED_MOVIE.title})).toBeVisible();
    return page;
}

test('partners link up, both add the same film, it becomes a match; favourites stop at the free limit',
    async ({browser, request}) => {
        const alice = await createVerifiedUser(request, 'alice');
        const bob = await createVerifiedUser(request, 'bob');

        const aliceCtx = await browser.newContext();
        const bobCtx = await browser.newContext();
        const a = await aliceCtx.newPage();
        const b = await bobCtx.newPage();

        // Alice invites Bob by username.
        await loginViaUi(a, alice.email);
        await a.goto('/couple');
        await a.getByPlaceholder('partner_username').fill(bob.username);
        await a.getByRole('button', {name: 'Send', exact: true}).click();
        await expect(a.getByText(/invitation sent|invite sent/i)).toBeVisible();

        // Bob accepts.
        await loginViaUi(b, bob.email);
        await b.goto('/couple');
        await expect(b.getByText('wants to create a couple space')).toBeVisible();
        await b.getByRole('button', {name: 'Accept invitation'}).click();
        await expect(b.getByText('Pending Invitations')).toHaveCount(0);

        // Alice adds the film to favourites (succeeds) and to the couple list.
        let dialog = await openSeedFilm(a);
        await dialog.getByRole('button', {name: 'Add to Favorites'}).click();
        await expect(dialog.getByRole('button', {name: 'In Favorites'})).toBeVisible();
        await dialog.getByRole('button', {name: 'Add to Couple List'}).click();
        await expect(dialog.getByText('Added to Couple Watchlist!')).toBeVisible();

        // Bob is already at the free favourites limit (1 in the e2e backend).
        // (A placeholder row; adding through the API would need a film the backend can look up.)
        sql(`INSERT INTO user_favorites (user_id, imdb_id, title, watch_status, created_at)
             SELECT id, 'tt9900099', 'Placeholder favourite', 'PLAN_TO_WATCH', now() FROM users
             WHERE email = '${bob.email}';`);

        dialog = await openSeedFilm(b);
        await dialog.getByRole('button', {name: 'Add to Couple List'}).click();
        await expect(dialog.getByText('Added to Couple Watchlist!')).toBeVisible();
        await dialog.getByRole('button', {name: 'Add to Favorites'}).click();
        await expect(b.getByText(/Free plan limit reached/).first()).toBeVisible();
        await expect(dialog.getByRole('button', {name: 'Add to Favorites'})).toBeVisible();

        // Both added the same film: it is a match for both partners.
        for (const page of [a, b]) {
            await page.goto('/couple');
            await expect(page.getByText(SEED_MOVIE.title).first()).toBeVisible();
            await expect(page.getByText('Match', {exact: true}).first()).toBeVisible();
        }

        // Alice's favourite is listed on her Favorites page.
        await a.goto('/favorites');
        await expect(a.getByText(SEED_MOVIE.title).first()).toBeVisible();

        await aliceCtx.close();
        await bobCtx.close();
    });
