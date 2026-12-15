import React from 'react';
import {describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';

const me = vi.hoisted(() => vi.fn());
const list = vi.hoisted(() => vi.fn());
vi.mock('@/entities/User', () => ({User: {me}}));
vi.mock('@/entities/UserFavorite', () => ({UserFavorite: {list}}));
const authValue = vi.hoisted(() => ({user: {id: 1}, isLoading: false}));
vi.mock('@/lib/AuthContext', () => ({useAuth: () => authValue}));
vi.mock('../components/movie/MovieDetails', () => ({default: () => null}));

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

    it('asks to log in only when there is no user', async () => {
        me.mockResolvedValueOnce(null);
        renderPage();
        expect(await screen.findByText('Please log in to view your favorites')).toBeInTheDocument();
    });
});
