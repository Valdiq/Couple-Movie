import React from 'react';
import {beforeEach, describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen, waitFor} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';

const couple = vi.hoisted(() => ({getPartner: vi.fn(), getInvites: vi.fn(), acceptInvite: vi.fn()}));
const films = vi.hoisted(() => ({list: vi.fn(), stats: vi.fn(), remove: vi.fn()}));
const auth = vi.hoisted(() => ({
    user: {id: 1}, isLoadingAuth: false, refreshUser: vi.fn(), myCoupleMovieIds: ['tt1'],
    addCoupleMovieId: vi.fn(), removeCoupleMovieId: vi.fn(),
}));
vi.mock('@/lib/AuthContext', () => ({useAuth: () => auth, useAuthUser: () => auth.user}));
vi.mock('@/entities/User', () => ({User: {me: vi.fn(async () => ({id: 1, firstname: 'Mia', username: 'mia'}))}}));
vi.mock('@/entities/Couple', () => ({Couple: couple}));
vi.mock('@/services/coupleMovieService', () => ({coupleMovieService: films}));
vi.mock('../components/movie/MovieDetails', () => ({default: () => null}));
vi.mock('@/components/taste/CompatibilityPanel', () => ({default: () => null}));
vi.mock('@/components/surprise/SurpriseMe', () => ({default: () => null}));
vi.mock('@/components/nights/MovieNights', () => ({default: () => null}));
vi.mock('@/components/nights/NightNotifyPrompt', () => ({default: () => null}));
vi.mock('@/components/wrapped/WrappedEntry', () => ({default: () => null}));
vi.mock('@/components/sealed/SealedRating', () => ({default: () => null, useSealedRatings: () => ({})}));

import Couple from './Couple';

const renderPage = () => render(<MemoryRouter><Couple/></MemoryRouter>);

describe('Couple', () => {
    beforeEach(() => {
        vi.clearAllMocks();
        couple.getInvites.mockResolvedValue([]);
        films.list.mockResolvedValue([{imdbId: 'tt1', title: 'Glass Meadow', isMatch: true, watchStatus: 'WATCHLIST'}]);
        films.stats.mockResolvedValue({matches: 1, watchlist: 1, watched: 0});
        films.remove.mockResolvedValue(null);
    });

    it('offers a retry, not "invite your partner", when the server does not answer', async () => {
        couple.getPartner.mockRejectedValueOnce(new Error('Network Error')).mockResolvedValue({id: 2, firstName: 'Leo'});
        renderPage();
        fireEvent.click(await screen.findByRole('button', {name: /try again/i}));
        expect(await screen.findByRole('button', {name: 'Glass Meadow'})).toBeInTheDocument();
    });

    it('takes a film off the shared list only after a question', async () => {
        couple.getPartner.mockResolvedValue({id: 2, firstName: 'Leo'});
        renderPage();
        fireEvent.click(await screen.findByRole('button', {name: /remove.*Glass Meadow/i}));
        const yes = await screen.findByRole('button', {name: 'Remove'});
        expect(films.remove).not.toHaveBeenCalled();
        fireEvent.click(yes);
        await waitFor(() => expect(films.remove).toHaveBeenCalledWith('tt1'));
    });

    it('tells the rest of the app about the partner after an invitation is accepted', async () => {
        couple.getPartner.mockResolvedValueOnce(null).mockResolvedValue({id: 2, firstName: 'Leo'});
        couple.getInvites.mockResolvedValueOnce([{id: 7, sender: {firstName: 'Leo', lastName: 'Lee'}}]);
        couple.acceptInvite.mockResolvedValue({});
        renderPage();
        fireEvent.click(await screen.findByRole('button', {name: /accept/i}));
        await waitFor(() => expect(auth.refreshUser).toHaveBeenCalled());
        expect(await screen.findByRole('button', {name: 'Glass Meadow'})).toBeInTheDocument();
    });
});
