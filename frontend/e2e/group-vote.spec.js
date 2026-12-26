// F-11: a voting night with three friends on three phones. The host starts a vote on three films from the group
// list and ranks them with the keyboard buttons; the others see only who voted, never how; the last ballot closes
// the vote and the ranked-choice result is explained. The ballot and result dialogs pass the axe gate.
import {expect, test} from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import {API, SEED_MOVIE, createVerifiedUser, loginViaUi, sql} from './helpers.js';

const TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'best-practice'];
// Long on purpose: a long title must not stretch the vote windows past the edge of the phone.
const ALPHA = 'Vote Night Alpha or: How I Learned to Stop Worrying and Love the Bomb';
const BETA = 'Vote Night Beta';

async function expectDialogAccessible(page) {
    await page.waitForFunction(() => document.getAnimations().every((a) => a.playState !== 'running'));
    const {violations} = await new AxeBuilder({page}).include('[role="dialog"]').withTags(TAGS).analyze();
    expect(violations.map((v) => `${v.impact} ${v.id}`)).toEqual([]);
}

async function expectNoSidewaysScroll(dialog) {
    expect(await dialog.evaluate((d) => d.scrollWidth - d.clientWidth)).toBeLessThanOrEqual(0);
}

async function castDefaultBallot(page) {
    await page.goto('/Group');
    await expect(page.getByText('Voted: 1 of 3')).toBeVisible();
    // Before the close nobody sees a count, only who voted.
    await expect(page.getByText(/Tonight's film|Round 1/)).toHaveCount(0);
    await page.getByRole('button', {name: 'Rank the films'}).click();
    const dialog = page.getByRole('dialog', {name: 'Rank the films'});
    await expect(dialog.getByRole('listitem').first()).toContainText(SEED_MOVIE.title);
    return dialog;
}

test('three friends rank in secret and the ranked-choice result is revealed', async ({browser, request}) => {
    const ana = await createVerifiedUser(request, 'votea');
    const ben = await createVerifiedUser(request, 'voteb');
    const cy = await createVerifiedUser(request, 'votec');
    // Ana hosts a group with the Group plan; three unwatched films are on its list (the catalogue has only the seed).
    const tag = Date.now().toString(36);
    sql(`UPDATE users SET group_plan_slots = 6 WHERE email = '${ana.email}';
         INSERT INTO watch_groups (created_at, owner_id, group_key, name)
         SELECT now(), id, 'vote-${tag}', 'Friday' FROM users WHERE email = '${ana.email}';
         INSERT INTO watch_group_members (group_id, user_id, joined_at)
         SELECT g.id, u.id, now() FROM watch_groups g, users u
          WHERE g.group_key = 'vote-${tag}' AND u.email IN ('${ana.email}', '${ben.email}', '${cy.email}');
         INSERT INTO watch_group_movies (group_id, imdb_id, title, added_by_user_id, created_at, watch_status)
         SELECT g.id, f.id, f.title, g.owner_id, now() + f.n * interval '1 second', 'PLAN_TO_WATCH'
           FROM watch_groups g,
                (VALUES ('${SEED_MOVIE.id}', '${SEED_MOVIE.title}', 1), ('tt9911001', '${ALPHA}', 2),
                        ('tt9911002', '${BETA}', 3)) AS f(id, title, n)
          WHERE g.group_key = 'vote-${tag}';`);

    const phone = {viewport: {width: 390, height: 844}, reducedMotion: 'reduce'};
    const contexts = await Promise.all([1, 2, 3].map(() => browser.newContext(phone)));
    const [a, b, c] = await Promise.all(contexts.map((ctx) => ctx.newPage()));

    // Ana picks the three films and starts a 1-hour vote; her ballot opens right away.
    await loginViaUi(a, ana.email);
    await a.goto('/Group');
    // R-18: on a phone the panels start closed, so the film list is on the first screen.
    const votePanel = a.getByRole('button', {name: 'Voting night'});
    await expect(votePanel).toHaveAttribute('aria-expanded', 'false');
    await votePanel.click();
    await a.getByRole('button', {name: 'Start a vote'}).click();
    const start = a.getByRole('dialog', {name: 'Start a vote'});
    for (const title of [SEED_MOVIE.title, ALPHA, BETA]) {
        await start.getByRole('button', {name: title, exact: true}).click();
    }
    await expectNoSidewaysScroll(start);
    await start.getByLabel('Voting closes in').selectOption('60');
    await start.getByRole('button', {name: 'Start the vote'}).click();

    // Ana ranks Beta first with the keyboard-accessible buttons: Beta, seed, Alpha.
    const aBallot = a.getByRole('dialog', {name: 'Rank the films'});
    await expect(aBallot).toBeVisible();
    await expectNoSidewaysScroll(aBallot);
    await aBallot.getByRole('button', {name: `Move ${BETA} up`}).click();
    await aBallot.getByRole('button', {name: `Move ${BETA} up`}).press('Enter');
    await expect(aBallot.getByRole('listitem').first()).toContainText(BETA);
    await expectDialogAccessible(a);
    await aBallot.getByRole('button', {name: 'Cast my vote'}).click();
    await expect(aBallot).toBeHidden();
    await expect(a.getByText('Voted: 1 of 3')).toBeVisible();

    // Ben votes the list order; the API never gives him Ana's ballot.
    await loginViaUi(b, ben.email);
    const bBallot = await castDefaultBallot(b);
    const voteId = sql(`SELECT v.id FROM group_votes v JOIN watch_groups g ON g.id = v.group_id
                         WHERE g.group_key = 'vote-${tag}'`);
    const seen = await (await request.get(`${API}/group-votes/${voteId}`,
        {headers: {Authorization: `Bearer ${ben.token}`}})).json();
    expect(seen.myRanking).toEqual([]);
    expect(seen.result).toBeNull();
    await bBallot.getByRole('button', {name: 'Cast my vote'}).click();
    await expect(b.getByText('Voted: 2 of 3')).toBeVisible();

    // Cy's ballot is the last one: the vote closes and the result opens. Seed film: 2 of 3 first choices.
    await loginViaUi(c, cy.email);
    await c.goto('/Group');
    await c.getByRole('button', {name: 'Rank the films'}).click();
    await c.getByRole('dialog', {name: 'Rank the films'}).getByRole('button', {name: 'Cast my vote'}).click();
    const result = c.getByRole('dialog', {name: 'The result'});
    await expect(result).toBeVisible();
    await expect(result.getByText('Won in the first round with a majority.')).toBeVisible();
    await expectNoSidewaysScroll(result);
    await expect(result.getByText(`${SEED_MOVIE.title} has 2 of 3 votes, a majority, and wins.`)).toBeVisible();
    await expectDialogAccessible(c);

    // Ana's page shows the result after a reload, with the same explanation.
    await a.reload();
    await expect(a.getByText(`Last vote: ${SEED_MOVIE.title} won.`)).toBeVisible();
    await a.getByRole('button', {name: 'See how it was counted'}).click();
    await expect(a.getByRole('dialog', {name: 'The result'}).getByText('Round 1')).toBeVisible();

    await Promise.all(contexts.map((ctx) => ctx.close()));
});
