import React from 'react';
import {beforeEach, describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen, waitFor, within} from '@testing-library/react';
import {MemoryRouter, Route, Routes} from 'react-router-dom';

const pick = vi.hoisted(() => vi.fn());
vi.mock('@/services/surpriseService', () => ({surpriseService: {pick}}));
// The real details dialog loads data of its own; here it only shows which film it opened.
vi.mock('@/components/movie/MovieDetails', () => ({
    default: ({movie, isOpen}) => (isOpen ? <p>details of {movie.title}</p> : null),
}));
const watchSettings = vi.hoisted(() => vi.fn());
vi.mock('@/services/watchService', () => ({watchService: {settings: watchSettings}}));
vi.mock('@/services/watchGroupService', () => ({watchGroupService: {
    getMyGroups: vi.fn().mockResolvedValue([{id: 7, name: 'Friday crew', groupKey: 'gk7'}]),
}}));
const authValue = vi.hoisted(() => ({
    user: {id: 1, partner_id: 2, surpriseMeRollsToday: 1, entitlements: {me: {upgraded: false}}},
    refreshUser: vi.fn(),
}));
vi.mock('@/lib/AuthContext', () => ({useAuth: () => authValue}));

import SurpriseMe from './SurpriseMe';

const film = (id, title) => ({imdbId: id, title, year: '1995', genre: 'Crime, Thriller', runtime: '170 min', poster: 'N/A'});
const PEOPLE = [{id: 1, name: 'Mia', you: true}, {id: 2, name: 'Anna', you: false}];
const COUPLE = {
    mode: 'COUPLE', together: true, unlockPlan: null, movie: film('tt1', 'Heat'), people: PEOPLE,
    reasons: [{type: 'GENRE', genre: 'Thriller', people: [1, 2]}, {type: 'SIMILAR', title: 'Zodiac', people: [1, 2]}],
};

const renderIt = () => render(
    <MemoryRouter initialEntries={['/']}>
        <Routes>
            <Route path="/" element={<SurpriseMe/>}/>
            <Route path="/Swipe" element={<p>swipe page</p>}/>
        </Routes>
    </MemoryRouter>);

describe('SurpriseMe', () => {
    beforeEach(() => {
        vi.clearAllMocks();
        watchSettings.mockResolvedValue({available: true, country: null, services: []});
    });

    it('F-03: offers "only on my services" once services are picked and sends it with the roll', async () => {
        watchSettings.mockResolvedValue({available: true, country: 'PL', services: [{id: 8, name: 'Netflix'}]});
        pick.mockResolvedValueOnce(COUPLE);
        renderIt();
        fireEvent.click(screen.getByRole('button', {name: /2 free surprises left today/}));
        fireEvent.click(await screen.findByRole('checkbox', {name: 'Only on my services'}));
        fireEvent.click(screen.getByRole('button', {name: 'Surprise us'}));
        await screen.findByRole('heading', {name: 'Heat (1995)'});
        expect(pick).toHaveBeenCalledWith('COUPLE', {mood: '', maxRuntime: '', era: 'ANY', myServices: true}, [], undefined);
    });

    it('F-03: no services filter without services or provider data', async () => {
        renderIt();
        fireEvent.click(screen.getByRole('button', {name: /2 free surprises left today/}));
        await screen.findByRole('option', {name: 'Friday crew'});
        await waitFor(() => expect(watchSettings).toHaveBeenCalled());
        expect(screen.queryByRole('checkbox', {name: 'Only on my services'})).not.toBeInTheDocument();
    });

    it('a linked couple gets one film for both, with why, and "another one" leaves out what was shown', async () => {
        pick.mockResolvedValueOnce(COUPLE)
            .mockResolvedValueOnce({...COUPLE, movie: film('tt2', 'Ronin'), reasons: [{type: 'POPULAR', people: []}]});
        renderIt();
        fireEvent.click(screen.getByRole('button', {name: /2 free surprises left today/}));
        expect(await screen.findByRole('option', {name: 'Friday crew'})).toBeInTheDocument();
        expect(screen.getByLabelText('Who is watching?')).toHaveValue('COUPLE');
        fireEvent.change(screen.getByLabelText('Length'), {target: {value: '120'}});
        fireEvent.click(screen.getByRole('radio', {name: 'A classic'}));
        fireEvent.click(screen.getByRole('button', {name: 'Surprise us'}));

        expect(await screen.findByRole('heading', {name: 'Heat (1995)'})).toBeInTheDocument();
        expect(pick).toHaveBeenCalledWith('COUPLE', {mood: '', maxRuntime: '120', era: 'CLASSIC'}, [], undefined);
        expect(screen.getByText('You both love Thriller films.')).toBeInTheDocument();
        expect(screen.getByText('You both liked Zodiac.')).toBeInTheDocument();
        expect(within(screen.getByRole('dialog')).getByText('1 free surprise left today')).toBeInTheDocument();

        fireEvent.click(screen.getByRole('button', {name: 'Another one'}));
        expect(await screen.findByRole('heading', {name: 'Ronin (1995)'})).toBeInTheDocument();
        // F-09: "another one" tells the backend the film shown before was passed over.
        expect(pick).toHaveBeenLastCalledWith('COUPLE', expect.anything(), ['tt1'], 'tt1');
        expect(screen.getByText(/A crowd favourite/)).toBeInTheDocument();
    });

    it('R-09: the result card offers only details and another one; details opens the film', async () => {
        pick.mockResolvedValue(COUPLE);
        renderIt();
        fireEvent.click(screen.getByRole('button', {name: /free surprises left/}));
        fireEvent.click(await screen.findByRole('button', {name: 'Surprise us'}));
        const card = (await screen.findByRole('heading', {name: 'Heat (1995)'})).closest('article');
        expect(within(card).getAllByRole('button').map((b) => b.textContent)).toEqual(['Details', 'Another one']);
        fireEvent.click(within(card).getByRole('button', {name: 'Details'}));
        expect(await screen.findByText('details of Heat')).toBeInTheDocument();
        expect(screen.queryByRole('heading', {name: 'Heat (1995)'})).not.toBeInTheDocument();
    });

    it('a group pick says which plan would blend everyone', async () => {
        pick.mockResolvedValue({...COUPLE, mode: 'GROUP', together: false, unlockPlan: 'GROUP',
            people: [...PEOPLE, {id: 3, name: 'Jo', you: false}],
            reasons: [{type: 'SIMILAR', title: 'Zodiac', people: [1]}]});
        renderIt();
        fireEvent.click(screen.getByRole('button', {name: /free surprises left/}));
        await screen.findByRole('option', {name: 'Friday crew'});
        fireEvent.change(screen.getByLabelText('Who is watching?'), {target: {value: 'g7'}});
        fireEvent.click(screen.getByRole('button', {name: 'Surprise us'}));
        expect(await screen.findByText('Because you liked Zodiac.')).toBeInTheDocument();
        expect(pick).toHaveBeenCalledWith({groupId: 7}, expect.anything(), [], undefined);
        expect(screen.getByText(/The host's Group plan blends everyone's taste/)).toBeInTheDocument();
        expect(screen.getByRole('link', {name: 'See plans'})).toHaveAttribute('href', '/Pricing?from=SURPRISE');
    });

    it('an empty result offers to start over, and the daily limit links to the plans', async () => {
        pick.mockRejectedValueOnce({response: {data: {code: 'SURPRISE_NO_FILMS', loosen: 'ERA'}}})
            .mockRejectedValueOnce({response: {data: {code: 'LIMIT_EXCEEDED', message: 'Used up today.'}}});
        renderIt();
        fireEvent.click(screen.getByRole('button', {name: /free surprises left/}));
        fireEvent.change(await screen.findByLabelText('Who is watching?'), {target: {value: 'ME'}});
        fireEvent.click(screen.getByRole('button', {name: 'Surprise me'}));
        expect(await screen.findByText('Nothing fits all of that')).toBeInTheDocument();
        // R-08: the backend names the choice to loosen.
        expect(screen.getByText(/Loosen the era/)).toBeInTheDocument();
        fireEvent.click(screen.getByRole('button', {name: 'Start over'}));
        fireEvent.click(screen.getByRole('button', {name: 'Surprise me'}));
        expect(await screen.findByText("That was today's last free surprise")).toBeInTheDocument();
        expect(screen.getByText('Used up today.')).toBeInTheDocument();
        expect(screen.getByRole('link', {name: 'See plans'})).toHaveAttribute('href', '/Pricing?from=SURPRISE');
        // The counter is refreshed only once the dialog closes (a refresh re-renders the page that holds it).
        expect(authValue.refreshUser).not.toHaveBeenCalled();
        fireEvent.keyDown(document.activeElement, {key: 'Escape'});
        await waitFor(() => expect(authValue.refreshUser).toHaveBeenCalledTimes(1));
    });

    it('R-08: a roll that takes too long ends with a clear message and the button to try again', async () => {
        pick.mockRejectedValueOnce({code: 'ECONNABORTED', message: 'timeout of 20000ms exceeded'});
        renderIt();
        fireEvent.click(screen.getByRole('button', {name: /free surprises left/}));
        fireEvent.click(await screen.findByRole('button', {name: 'Surprise us'}));
        expect(await screen.findByRole('alert')).toHaveTextContent('This is taking too long. Please try again.');
        expect(screen.getByRole('button', {name: 'Surprise us'})).toBeInTheDocument();
    });
});
