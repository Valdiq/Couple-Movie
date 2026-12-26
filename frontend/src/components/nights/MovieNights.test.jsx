import React from 'react';
import {beforeEach, describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen, waitFor, within} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';

const svc = vi.hoisted(() => ({
    couple: vi.fn(), group: vi.fn(), get: vi.fn(), planCouple: vi.fn(), planGroup: vi.fn(), update: vi.fn(),
    rsvp: vi.fn(), linkVote: vi.fn(), watched: vi.fn(), skip: vi.fn(), cancel: vi.fn(),
}));
const autocomplete = vi.hoisted(() => vi.fn());
vi.mock('@/services/movieNightService', () => ({movieNightService: svc}));
vi.mock('@/services/movieService', () => ({movieService: {autocomplete, getPoster: async () => null}}));

import MovieNights, {defaultStart, splitLocal, tally} from './MovieNights';

const night = (over = {}) => ({
    id: 3, kind: 'COUPLE', groupId: null, startsAt: '2030-12-24T19:00:00', localStart: '2030-12-24T20:00:00',
    timeZone: 'Europe/Warsaw', film: null, voteId: null, voteOpen: false, repeatWeekly: false, status: 'PLANNED',
    started: false, createdBy: 'Anna', createdByMe: false, canEdit: true, myAnswer: null,
    people: [{userId: 1, name: 'Mia', me: true, answer: null}, {userId: 2, name: 'Anna', me: false, answer: 'YES'}],
    ...over,
});
const FILMS = [{imdbId: 'tt1', title: 'Dune', watchStatus: 'PLAN_TO_WATCH'}, {imdbId: 'tt9', title: 'Seen', watchStatus: 'WATCHED'}];

const renderIt = (props = {}, path = '/Couple') => render(
    <MemoryRouter initialEntries={[path]}><MovieNights kind="couple" films={FILMS} {...props}/></MemoryRouter>);

describe('MovieNights helpers (F-12)', () => {
    it('defaults to 20:00 today, or tomorrow when that is under an hour away', () => {
        expect(defaultStart(new Date(2026, 11, 19, 12, 0))).toEqual({date: '2026-12-19', time: '20:00'});
        expect(defaultStart(new Date(2026, 11, 31, 19, 30))).toEqual({date: '2027-01-01', time: '20:00'});
    });

    it('splits a local start and counts the answers', () => {
        expect(splitLocal('2026-12-24T20:00:00')).toEqual({date: '2026-12-24', time: '20:00'});
        expect(tally([{answer: 'YES'}, {answer: 'NO'}, {answer: 'YES'}, {answer: null}])).toEqual({yes: 2, maybe: 0, no: 1});
    });
});

describe('MovieNights (F-12)', () => {
    beforeEach(() => {
        Object.values(svc).forEach((f) => f.mockReset());
        autocomplete.mockReset();
    });

    it('without Duo shows a locked preview with an unlock link and no plan button', async () => {
        svc.couple.mockResolvedValue({entitled: false, unlockPlan: 'DUO', upcoming: [], watched: []});
        renderIt();
        expect(await screen.findByRole('link', {name: 'Unlock with Duo'})).toHaveAttribute('href', '/Pricing?from=NIGHTS');
        expect(screen.queryByRole('button', {name: 'Plan a night'})).not.toBeInTheDocument();
    });

    it('plans a night with a film from the list, in the chosen time zone', async () => {
        svc.couple.mockResolvedValue({entitled: true, unlockPlan: 'DUO', upcoming: [], watched: []});
        svc.planCouple.mockResolvedValue(night());
        renderIt();
        fireEvent.click(await screen.findByRole('button', {name: 'Plan a night'}));
        const dialog = await screen.findByRole('dialog', {name: 'Plan a movie night'});
        fireEvent.change(within(dialog).getByLabelText('Date'), {target: {value: '2030-12-24'}});
        fireEvent.change(within(dialog).getByLabelText('Time'), {target: {value: '20:00'}});
        fireEvent.change(within(dialog).getByLabelText('Time zone'), {target: {value: 'UTC'}});
        fireEvent.click(within(dialog).getByLabelText('Pick a film now'));
        // Watched films are not offered.
        expect(within(dialog).queryByRole('button', {name: 'Seen'})).not.toBeInTheDocument();
        const submit = within(dialog).getByRole('button', {name: 'Plan the night'});
        expect(submit).toBeDisabled();
        fireEvent.click(within(dialog).getByRole('button', {name: 'Dune'}));
        fireEvent.click(within(dialog).getByLabelText('Repeat every week'));
        fireEvent.click(submit);
        await waitFor(() => expect(svc.planCouple).toHaveBeenCalledWith(
            {localStart: '2030-12-24T20:00', timeZone: 'UTC', imdbId: 'tt1', repeatWeekly: true}));
    });

    it('shows the server reason when planning fails', async () => {
        svc.couple.mockResolvedValue({entitled: true, unlockPlan: 'DUO', upcoming: [], watched: []});
        svc.planCouple.mockRejectedValue({response: {data: {code: 'TIME_SKIPPED'}}});
        renderIt();
        fireEvent.click(await screen.findByRole('button', {name: 'Plan a night'}));
        const dialog = await screen.findByRole('dialog', {name: 'Plan a movie night'});
        fireEvent.click(within(dialog).getByRole('button', {name: 'Plan the night'}));
        expect(await within(dialog).findByRole('alert')).toHaveTextContent(/doesn't exist in this time zone/);
    });

    it('answers yes, maybe or no and shows who is coming', async () => {
        svc.couple.mockResolvedValue({entitled: true, unlockPlan: 'DUO', upcoming: [night()], watched: []});
        svc.rsvp.mockResolvedValue(night({myAnswer: 'MAYBE'}));
        renderIt();
        const group = await screen.findByRole('group', {name: 'Are you coming?'});
        expect(screen.getByText('1 yes · 0 maybe · 0 no')).toBeInTheDocument();
        expect(screen.getByText('Anna · Yes')).toBeInTheDocument();
        fireEvent.click(within(group).getByRole('button', {name: 'Maybe'}));
        await waitFor(() => expect(svc.rsvp).toHaveBeenCalledWith(3, 'MAYBE'));
        expect(screen.getByText('Add to calendar')).toBeInTheDocument();
    });

    it('a weekly night can be skipped and a group night without a film offers a vote', async () => {
        svc.group.mockResolvedValue({entitled: true, unlockPlan: 'GROUP', watched: [],
            upcoming: [night({kind: 'GROUP', groupId: 5, repeatWeekly: true})]});
        svc.skip.mockResolvedValue(night({status: 'SKIPPED'}));
        renderIt({kind: 'group', group: {id: 5}}, '/Group');
        expect(await screen.findByRole('link', {name: 'Start a vote for this night'})).toHaveAttribute('href', '/Group?voteFor=3');
        fireEvent.click(screen.getByRole('button', {name: 'Skip this week'}));
        await waitFor(() => expect(svc.skip).toHaveBeenCalledWith(3));
        await waitFor(() => expect(svc.group).toHaveBeenCalledTimes(2));
    });

    it('cancels a night only after a question, and a failed reload keeps what is on the page', async () => {
        svc.couple.mockResolvedValueOnce({entitled: true, unlockPlan: 'DUO', upcoming: [night({repeatWeekly: true})], watched: []});
        svc.cancel.mockResolvedValue(null);
        renderIt();
        fireEvent.click(await screen.findByRole('button', {name: 'Cancel night'}));
        const dialog = await screen.findByRole('alertdialog', {name: 'Cancel this movie night?'});
        expect(dialog).toHaveTextContent('It will not repeat every week any more.');
        expect(svc.cancel).not.toHaveBeenCalled();
        svc.couple.mockRejectedValue(new Error('Network Error'));
        fireEvent.click(within(dialog).getByRole('button', {name: 'Cancel night'}));
        await waitFor(() => expect(svc.cancel).toHaveBeenCalledWith(3));
        await waitFor(() => expect(svc.couple).toHaveBeenCalledTimes(2));
        expect(screen.getByRole('button', {name: 'Plan a night'})).toBeInTheDocument();
    });

    it('after the start asks how it was and marks it watched', async () => {
        const film = {imdbId: 'tt1', title: 'Dune', poster: null, year: '2021'};
        svc.couple.mockResolvedValue({entitled: true, unlockPlan: 'DUO', upcoming: [night({started: true, film})], watched: []});
        svc.watched.mockResolvedValue(night({started: true, film, status: 'WATCHED'}));
        const onWatched = vi.fn();
        renderIt({onWatched});
        expect(await screen.findByText('How was the night?')).toBeInTheDocument();
        fireEvent.click(screen.getByRole('button', {name: 'We watched it'}));
        await waitFor(() => expect(onWatched).toHaveBeenCalledWith('tt1'));
        expect(svc.watched).toHaveBeenCalledWith(3);
    });
});
