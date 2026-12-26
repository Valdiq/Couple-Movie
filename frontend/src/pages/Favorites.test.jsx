import React from 'react';
import {describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen, waitFor} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';

const me = vi.hoisted(() => vi.fn());
const list = vi.hoisted(() => vi.fn());
vi.mock('@/entities/User', () => ({User: {me}}));
vi.mock('@/entities/UserFavorite', () => ({UserFavorite: {list, remove: vi.fn(async () => {})}}));
const authValue = vi.hoisted(() => ({user: {id: 1}, userFavorites: ['tt1'], removeFavoriteId: vi.fn()}));
vi.mock('@/lib/AuthContext', () => ({useAuth: () => authValue, useAuthUser: () => authValue.user}));
vi.mock('@/components/taste/MyTaste', () => ({default: () => null}));
const toast = vi.hoisted(() => vi.fn());
vi.mock('@/components/ui/use-toast', () => ({useToast: () => ({toast})}));
vi.mock('../components/movie/MovieDetails', () => ({default: () => null}));

import {UserFavorite} from '@/entities/UserFavorite';
import Favorites from './Favorites';

const renderPage = () => render(<MemoryRouter><Favorites/></MemoryRouter>);

describe('Favorites', () => {
    it('shows "Can\'t reach the server" with retry when the API is down', async () => {
        me.mockRejectedValueOnce(new Error('Network Error'));
        renderPage();
        expect(await screen.findByText("Can't reach the server")).toBeInTheDocument();
        expect(screen.queryByText(/please log in/i)).not.toBeInTheDocument();

        me.mockResolvedValueOnce({id: 1});
        list.mockResolvedValueOnce([]);
        fireEvent.click(screen.getByRole('button', {name: /try again/i}));
        expect(await screen.findByText('No favorites yet')).toBeInTheDocument();
    });

    it('shows the retry state when the favorites call returns 500', async () => {
        me.mockResolvedValueOnce({id: 1});
        list.mockRejectedValueOnce({response: {status: 500}});
        renderPage();
        expect(await screen.findByText("Can't reach the server")).toBeInTheDocument();
    });

    it('a removed film is no longer marked as a favorite elsewhere', async () => {
        me.mockResolvedValueOnce({id: 1});
        list.mockResolvedValueOnce([{imdbId: 'tt1', title: 'Glass Meadow', watchStatus: 'PLAN_TO_WATCH'}]);
        renderPage();
        const trash = await screen.findByRole('button', {name: /remove.*Glass Meadow/i});
        // One slip of a finger must not lose the film and its rating.
        fireEvent.click(trash);
        fireEvent.click(await screen.findByRole('button', {name: 'Go back'}));
        expect(UserFavorite.remove).not.toHaveBeenCalled();
        await waitFor(() => expect(screen.queryByRole('alertdialog')).toBeNull());

        fireEvent.click(trash);
        fireEvent.click(await screen.findByRole('button', {name: 'Remove'}));
        await waitFor(() => expect(authValue.removeFavoriteId).toHaveBeenCalledWith('tt1'));
        await waitFor(() => expect(screen.queryByText('Glass Meadow')).not.toBeInTheDocument());
    });

    it('a change the server refused goes back and says so', async () => {
        me.mockResolvedValueOnce({id: 1});
        list.mockResolvedValueOnce([{imdbId: 'tt1', title: 'Glass Meadow', watchStatus: 'PLAN_TO_WATCH'}]);
        UserFavorite.updateStatus = vi.fn().mockRejectedValue(new Error('Network Error'));
        renderPage();
        fireEvent.click(await screen.findByRole('button', {name: /watch/i}));
        await waitFor(() => expect(toast).toHaveBeenCalledWith(expect.objectContaining({variant: 'destructive'})));
        expect(screen.queryByText('Your rating')).not.toBeInTheDocument();
    });

    it('asks to log in only when there is no user', async () => {
        me.mockResolvedValueOnce(null);
        renderPage();
        expect(await screen.findByText('Please log in to view your favorites')).toBeInTheDocument();
    });
});
