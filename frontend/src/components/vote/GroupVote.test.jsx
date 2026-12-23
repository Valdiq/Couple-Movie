import React from 'react';
import {beforeEach, describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen, waitFor, within} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';

const forGroup = vi.hoisted(() => vi.fn());
const start = vi.hoisted(() => vi.fn());
const ballot = vi.hoisted(() => vi.fn());
const cancel = vi.hoisted(() => vi.fn());
const autocomplete = vi.hoisted(() => vi.fn());
vi.mock('@/services/groupVoteService', () => ({groupVoteService: {forGroup, start, ballot, cancel, get: vi.fn()}}));
vi.mock('@/services/movieService', () => ({movieService: {autocomplete, getPoster: async () => null}}));
vi.mock('@/services/surpriseService', () => ({surpriseService: {pick: vi.fn()}}));
vi.mock('@/services/liveSwipeService', () => ({liveSwipeService: {get: vi.fn()}}));
vi.mock('@/services/watchGroupService', () => ({watchGroupService: {addMovie: vi.fn()}}));
const linkVote = vi.hoisted(() => vi.fn());
vi.mock('@/services/movieNightService', () => ({movieNightService: {linkVote}}));

import GroupVote, {explainRound, moveItem} from './GroupVote';

const GROUP = {
    id: 5, groupKey: 'key', movies: [
        {imdbId: 'tt1', title: 'Dune', watchStatus: 'PLAN_TO_WATCH'},
        {imdbId: 'tt2', title: 'Heat', watchStatus: 'PLAN_TO_WATCH'},
        {imdbId: 'tt3', title: 'Alien', watchStatus: 'WATCHLIST'},
        {imdbId: 'tt4', title: 'Seen It', watchStatus: 'WATCHED'},
    ],
};
const candidates = [{imdbId: 'tt1', title: 'Dune'}, {imdbId: 'tt2', title: 'Heat'}, {imdbId: 'tt3', title: 'Alien'}];
const openVote = (over = {}) => ({
    id: 9, groupId: 5, status: 'OPEN', outcome: null, startedBy: 'Leo', startedByMe: false, canCancel: false,
    createdAt: '2026-12-19T18:00:00', deadlineAt: '2026-12-19T20:00:00', closedAt: null, candidates,
    voters: [{userId: 1, name: 'Mia', me: true, voted: false}, {userId: 2, name: 'Leo', me: false, voted: true}],
    myRanking: [], result: null, ...over,
});

const renderIt = (path = '/Group') => render(<MemoryRouter initialEntries={[path]}><GroupVote group={GROUP}/></MemoryRouter>);

const t = (key, vars) => `${key}${vars ? JSON.stringify(vars) : ''}`;

describe('GroupVote helpers (F-11)', () => {
    it('moves an item and ignores moves past the ends', () => {
        expect(moveItem(['a', 'b', 'c'], 2, 0)).toEqual(['c', 'a', 'b']);
        expect(moveItem(['a', 'b'], 0, -1)).toEqual(['a', 'b']);
    });

    it('explains a tie-break, an elimination and exhausted ballots', () => {
        const title = (id) => ({tt1: 'Dune', tt2: 'Heat'}[id]);
        const lines = explainRound({winner: null, eliminated: 'tt2', tied: ['tt1', 'tt2'], tieBreak: 'DRAW', exhausted: 1,
            needed: 2, continuing: 2, tallies: []}, title, 42, t);
        expect(lines).toEqual(['result.tie.DRAW{"names":"Dune, Heat","title":"Heat","seed":42}',
            'result.out{"title":"Heat","needed":2}', 'result.exhausted{"count":1}']);
        expect(explainRound({winner: 'tt1', tallies: [{imdbId: 'tt1', votes: 3}], continuing: 4, exhausted: 0}, title, 1, t))
            .toEqual(['result.majority{"title":"Dune","votes":3,"total":4}']);
    });
});

describe('GroupVote (F-11)', () => {
    beforeEach(() => {
        [forGroup, start, ballot, cancel, autocomplete, linkVote].forEach((f) => f.mockReset());
    });

    it('a group without the host plan sees a locked preview, never a start button', async () => {
        forGroup.mockResolvedValue({entitled: false, unlockPlan: 'GROUP', open: null, recent: []});
        renderIt();
        expect(await screen.findByRole('link', {name: 'Unlock with the Group plan'})).toHaveAttribute('href', '/Pricing?from=VOTING');
        expect(screen.queryByRole('button', {name: 'Start a vote'})).not.toBeInTheDocument();
    });

    it('starts a vote from the group list once three films are picked', async () => {
        forGroup.mockResolvedValue({entitled: true, unlockPlan: 'GROUP', open: null, recent: []});
        start.mockResolvedValue(openVote({startedByMe: true}));
        renderIt();
        fireEvent.click(await screen.findByRole('button', {name: 'Start a vote'}));
        const dialog = await screen.findByRole('dialog', {name: 'Start a vote'});
        expect(within(dialog).queryByRole('button', {name: 'Seen It'})).not.toBeInTheDocument();
        const submit = within(dialog).getByRole('button', {name: 'Pick 3 more'});
        expect(submit).toBeDisabled();
        for (const name of ['Dune', 'Heat', 'Alien']) {
            fireEvent.click(within(dialog).getByRole('button', {name}));
        }
        expect(within(dialog).getByRole('button', {name: 'Dune'})).toHaveAttribute('aria-pressed', 'true');
        fireEvent.change(within(dialog).getByLabelText('Voting closes in'), {target: {value: '60'}});
        fireEvent.click(within(dialog).getByRole('button', {name: 'Start the vote'}));
        await waitFor(() => expect(start).toHaveBeenCalledWith(5, [
            {imdbId: 'tt1', source: 'LIST'}, {imdbId: 'tt2', source: 'LIST'}, {imdbId: 'tt3', source: 'LIST'}], 60));
        // The ballot opens right away for the starter.
        expect(await screen.findByRole('dialog', {name: 'Rank the films'})).toBeInTheDocument();
    });

    it('ranks with the keyboard buttons and sends the order, first choice first', async () => {
        forGroup.mockResolvedValue({entitled: true, unlockPlan: 'GROUP', open: openVote(), recent: []});
        ballot.mockResolvedValue(openVote({myRanking: ['tt3', 'tt1', 'tt2']}));
        renderIt();
        expect(await screen.findByText('Voted: 1 of 2')).toBeInTheDocument();
        fireEvent.click(screen.getByRole('button', {name: 'Rank the films'}));
        const dialog = await screen.findByRole('dialog', {name: 'Rank the films'});
        expect(within(dialog).getByRole('button', {name: 'Move Dune up'})).toBeDisabled();
        fireEvent.click(within(dialog).getByRole('button', {name: 'Move Alien up'}));
        fireEvent.click(within(dialog).getByRole('button', {name: 'Move Alien up'}));
        expect(within(dialog).getByText('Alien is now number 1 of 3.')).toBeInTheDocument();
        expect(document.activeElement).toBe(within(dialog).getByRole('button', {name: 'Move Alien down'}));
        fireEvent.click(within(dialog).getByRole('button', {name: 'Cast my vote'}));
        await waitFor(() => expect(ballot).toHaveBeenCalledWith(9, ['tt3', 'tt1', 'tt2']));
    });

    it('a closed vote shows the winner and explains each round', async () => {
        const result = {
            winner: 'tt2', ballots: 3, seed: 7, rounds: [
                {number: 1, tallies: [{imdbId: 'tt1', votes: 1}, {imdbId: 'tt2', votes: 1}, {imdbId: 'tt3', votes: 1}],
                    continuing: 3, exhausted: 0, needed: 2, winner: null, eliminated: 'tt3', tied: ['tt1', 'tt2', 'tt3'],
                    tieBreak: 'TASTE'},
                {number: 2, tallies: [{imdbId: 'tt1', votes: 1}, {imdbId: 'tt2', votes: 2}], continuing: 3, exhausted: 0,
                    needed: 2, winner: 'tt2', eliminated: null, tied: [], tieBreak: null},
            ],
        };
        const closed = openVote({status: 'CLOSED', outcome: 'ALL_VOTED', myRanking: ['tt2'], result,
            candidates: candidates.map((c) => ({...c, tasteFit: 40}))});
        forGroup.mockResolvedValue({entitled: true, unlockPlan: 'GROUP', open: null, recent: [closed]});
        renderIt('/Group?vote=9');
        const dialog = await screen.findByRole('dialog', {name: 'The result'});
        expect(within(dialog).getAllByText('Heat')[0]).toHaveClass('text-lg');
        expect(within(dialog).getByText('Decided in round 2.')).toBeInTheDocument();
        expect(within(dialog).getByText(/Alien fits the group's taste least/)).toBeInTheDocument();
        expect(within(dialog).getByText('Heat has 2 of 3 votes, a majority, and wins.')).toBeInTheDocument();
        // Heat is on the group list already: no "add" button.
        expect(within(dialog).queryByRole('button', {name: 'Add to the group list'})).not.toBeInTheDocument();
    });

    it('a movie night asks for a vote: a running vote decides that night (F-12)', async () => {
        forGroup.mockResolvedValue({entitled: true, unlockPlan: 'GROUP', open: openVote(), recent: []});
        linkVote.mockResolvedValue({});
        const changed = vi.fn();
        window.addEventListener('movie-nights:changed', changed);
        renderIt('/Group?voteFor=3');
        await waitFor(() => expect(linkVote).toHaveBeenCalledWith('3', 9));
        await waitFor(() => expect(changed).toHaveBeenCalled());
        expect(await screen.findByRole('dialog', {name: 'Rank the films'})).toBeInTheDocument();
        window.removeEventListener('movie-nights:changed', changed);
    });

    it('a movie night without a running vote opens the start dialog and links the new vote (F-12)', async () => {
        forGroup.mockResolvedValue({entitled: true, unlockPlan: 'GROUP', open: null, recent: []});
        start.mockResolvedValue(openVote({id: 11, startedByMe: true}));
        linkVote.mockResolvedValue({});
        renderIt('/Group?voteFor=4');
        const dialog = await screen.findByRole('dialog', {name: 'Start a vote'});
        for (const name of ['Dune', 'Heat', 'Alien']) {
            fireEvent.click(within(dialog).getByRole('button', {name}));
        }
        fireEvent.click(within(dialog).getByRole('button', {name: 'Start the vote'}));
        await waitFor(() => expect(linkVote).toHaveBeenCalledWith('4', 11));
    });
});
