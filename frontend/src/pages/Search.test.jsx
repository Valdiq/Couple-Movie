import React from 'react';
import {describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen, waitFor} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';

const movie = vi.hoisted(() => ({
    search: vi.fn(), filter: vi.fn(), aiSearch: vi.fn(), autocomplete: vi.fn().mockResolvedValue([]),
    getDetails: vi.fn().mockResolvedValue(null),
}));
vi.mock('@/entities/Movie', () => ({Movie: movie}));
vi.mock('@/lib/AuthContext', () => ({
    useAuth: () => ({user: null, userFavorites: [], isAuthenticated: false, myCoupleMovieIds: []}),
}));

import Search from './Search';

window.scrollTo = vi.fn();

const show = {id: 'tt2', title: 'Harbour Show', type: 'series', year: '2020–'};
const film = {id: 'tt1', title: 'Harbour Film', type: 'movie', year: '2001'};

describe('Search content type (F-10)', () => {
    it('a type alone lists series from the API; on search results it narrows them', async () => {
        movie.filter.mockResolvedValue({movies: [show], totalHits: 1});
        movie.search.mockResolvedValue([film, show]);
        render(<MemoryRouter><Search/></MemoryRouter>);

        fireEvent.click(screen.getByRole('button', {name: /Filters/}));
        const series = screen.getByRole('radio', {name: 'Series'});
        expect(screen.getByRole('radio', {name: 'All'})).toHaveAttribute('aria-checked', 'true');
        fireEvent.click(series);
        expect(series).toHaveAttribute('aria-checked', 'true');
        await waitFor(() => expect(movie.filter).toHaveBeenCalledWith([], [], 0, 20, false, 'series'));
        expect((await screen.findAllByText('Harbour Show')).length).toBeGreaterThan(0);

        fireEvent.change(screen.getByPlaceholderText('Search by movie title...'), {target: {value: 'harbour'}});
        fireEvent.submit(screen.getByPlaceholderText('Search by movie title...').closest('form'));
        await waitFor(() => expect(movie.search).toHaveBeenCalledWith('harbour'));
        expect((await screen.findAllByText('Harbour Show')).length).toBeGreaterThan(0);
        expect(screen.queryAllByText('Harbour Film')).toHaveLength(0);

        fireEvent.click(screen.getByRole('radio', {name: 'Films'}));
        expect((await screen.findAllByText('Harbour Film')).length).toBeGreaterThan(0);
        expect(screen.queryAllByText('Harbour Show')).toHaveLength(0);
    });
});
