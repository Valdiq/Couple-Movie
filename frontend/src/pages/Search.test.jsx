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

const trending = vi.hoisted(() => ({data: []}));
vi.mock('@/components/movie/useTrending', () => ({useTrending: () => trending}));

import Search from './Search';

window.scrollTo = vi.fn();

const show = {id: 'tt2', title: 'Harbour Show', type: 'series', year: '2020–'};
const film = {id: 'tt1', title: 'Harbour Film', type: 'movie', year: '2001'};

describe('Trending on the Search page', () => {
    it('is there before the first search and gives way to the results', async () => {
        trending.data = [{id: 'tt9', title: 'Popular One', type: 'movie', year: '2026'}];
        movie.search.mockResolvedValue([film]);
        render(<MemoryRouter><Search/></MemoryRouter>);
        expect(screen.getByRole('heading', {name: 'Trending this week'})).toBeInTheDocument();
        expect(screen.getByRole('button', {name: 'Popular One'})).toBeInTheDocument();
        const box = screen.getByPlaceholderText('Search by movie title...');
        fireEvent.change(box, {target: {value: 'harbour'}});
        fireEvent.submit(box.closest('form'));
        expect(await screen.findByRole('button', {name: 'Harbour Film'})).toBeInTheDocument();
        expect(screen.queryByText('Popular One')).toBeNull();
        trending.data = [];
    });
});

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

const page = (n) => Array.from({length: 20}, (_, i) => ({id: `tt${n}${i}`, title: `Film ${n}-${i}`, type: 'movie'}));

describe('Search pagination (R-12)', () => {
    it('a new page scrolls back to the top of the results', async () => {
        const scroll = vi.fn();
        Element.prototype.scrollIntoView = scroll;
        movie.filter.mockImplementation(async (g, e, p) => ({movies: page(p), totalHits: 45}));
        render(<MemoryRouter><Search/></MemoryRouter>);

        fireEvent.click(screen.getByRole('button', {name: /Filters/}));
        fireEvent.click(screen.getByRole('button', {name: 'Drama'}));
        expect((await screen.findAllByText('Film 0-0')).length).toBeGreaterThan(0);
        expect(scroll).not.toHaveBeenCalled();

        fireEvent.click(screen.getByRole('button', {name: 'Next page'}));
        expect(scroll).toHaveBeenCalledWith(expect.objectContaining({block: 'start'}));
        expect((await screen.findAllByText('Film 1-0')).length).toBeGreaterThan(0);
        expect(movie.filter).toHaveBeenLastCalledWith(['Drama'], [], 1, 20, false, undefined);
    });
});

describe('Search filters (R-13)', () => {
    it('on phones the filters open in a sheet with "Show N results", and active filters become removable chips', async () => {
        const original = window.matchMedia;
        window.matchMedia = (q) => ({matches: false, media: q, addEventListener() {}, removeEventListener() {}});
        Element.prototype.scrollIntoView = vi.fn();
        movie.filter.mockResolvedValue({movies: page(0), totalHits: 45});
        try {
            render(<MemoryRouter><Search/></MemoryRouter>);
            fireEvent.click(screen.getByRole('button', {name: /Filters/}));
            const sheet = await screen.findByRole('dialog', {name: 'Filters'});

            const drama = screen.getByRole('button', {name: 'Drama'});
            fireEvent.click(drama);
            expect(drama).toHaveAttribute('aria-pressed', 'true');
            fireEvent.click(screen.getByRole('switch', {name: /Award Winners Only/}));
            // Moods are folded on phones; the section opens on tap.
            const moods = screen.getByRole('button', {name: /Emotions/});
            expect(moods).toHaveAttribute('aria-expanded', 'false');
            fireEvent.click(moods);
            fireEvent.click(screen.getByRole('button', {name: 'Cozy'}));

            fireEvent.click(await screen.findByRole('button', {name: 'Show 45 results'}));
            await waitFor(() => expect(sheet).not.toBeInTheDocument());
            expect(movie.filter).toHaveBeenLastCalledWith(['Drama'], ['cozy'], 0, 20, true, undefined);

            fireEvent.click(screen.getByRole('button', {name: 'Remove filter: Drama'}));
            await waitFor(() => expect(movie.filter).toHaveBeenLastCalledWith([], ['cozy'], 0, 20, true, undefined));
            fireEvent.click(screen.getByRole('button', {name: 'Clear All'}));
            expect(screen.queryByRole('group', {name: 'Active filters'})).not.toBeInTheDocument();
        } finally {
            window.matchMedia = original;
        }
    });

    it('the type is one radio group: arrow keys move the choice', () => {
        movie.filter.mockResolvedValue({movies: [], totalHits: 0});
        render(<MemoryRouter><Search/></MemoryRouter>);
        fireEvent.click(screen.getByRole('button', {name: /Filters/}));
        const all = screen.getByRole('radio', {name: 'All'});
        expect(all).toHaveAttribute('tabindex', '0');
        expect(screen.getByRole('radio', {name: 'Films'})).toHaveAttribute('tabindex', '-1');
        fireEvent.keyDown(all, {key: 'ArrowRight'});
        expect(screen.getByRole('radio', {name: 'Films'})).toHaveAttribute('aria-checked', 'true');
        expect(document.activeElement).toBe(screen.getByRole('radio', {name: 'Films'}));
    });
});

describe('Search box', () => {
    const type = async (text) => {
        render(<MemoryRouter><Search/></MemoryRouter>);
        const box = screen.getByPlaceholderText('Search by movie title...');
        fireEvent.change(box, {target: {value: text}});
        return box;
    };

    it('suggestions close on Escape and when a search starts, also when they arrive late', async () => {
        movie.search.mockResolvedValue([show]);
        movie.autocomplete.mockResolvedValue([film]);
        const box = await type('harbour');
        expect(await screen.findByText('Harbour Film')).toBeInTheDocument();
        fireEvent.keyDown(box, {key: 'Escape'});
        await waitFor(() => expect(screen.queryByText('Harbour Film')).toBeNull());

        let answer;
        movie.autocomplete.mockReturnValue(new Promise((resolve) => (answer = resolve)));
        movie.autocomplete.mockClear();
        fireEvent.change(box, {target: {value: 'harbour f'}});
        await waitFor(() => expect(movie.autocomplete).toHaveBeenCalled());
        fireEvent.submit(box.closest('form'));
        answer([film]);
        expect((await screen.findAllByText('Harbour Show')).length).toBeGreaterThan(0);
        expect(screen.queryByText('Harbour Film')).toBeNull();
    });

    it('AI search asks a visitor to log in instead of saying nothing was found', async () => {
        movie.aiSearch.mockClear();
        const box = await type('a rainy love story');
        fireEvent.click(screen.getByRole('switch'));
        fireEvent.submit(box.closest('form'));
        expect(await screen.findByText('Log in to use AI search')).toBeInTheDocument();
        expect(screen.getByRole('link', {name: 'Log In'})).toHaveAttribute('href', '/login');
        expect(movie.aiSearch).not.toHaveBeenCalled();
    });
});

describe('Search when answers come late or not at all', () => {
    const searchFor = (text) => {
        const box = screen.getByPlaceholderText('Search by movie title...');
        fireEvent.change(box, {target: {value: text}});
        fireEvent.submit(box.closest('form'));
    };

    it('a slow answer to an earlier filter does not replace the newer one', async () => {
        const answers = {};
        movie.filter.mockImplementation((genres) => new Promise((resolve) => { answers[genres.join()] = resolve; }));
        render(<MemoryRouter><Search/></MemoryRouter>);
        fireEvent.click(screen.getByRole('button', {name: /Filters/}));
        fireEvent.click(screen.getByRole('button', {name: 'Drama'}));
        fireEvent.click(screen.getByRole('button', {name: 'Comedy'}));
        answers['Drama,Comedy']({movies: [film], totalHits: 1});
        expect((await screen.findAllByText('Harbour Film')).length).toBeGreaterThan(0);
        answers.Drama({movies: [show], totalHits: 1});
        await new Promise((r) => setTimeout(r, 20));
        expect(screen.queryAllByText('Harbour Show')).toHaveLength(0);
    });

    it('no connection offers a retry instead of "nothing found"', async () => {
        movie.search.mockRejectedValueOnce(new Error('Network Error')).mockResolvedValueOnce([film]);
        render(<MemoryRouter><Search/></MemoryRouter>);
        searchFor('harbour');
        fireEvent.click(await screen.findByRole('button', {name: /try again/i}));
        expect((await screen.findAllByText('Harbour Film')).length).toBeGreaterThan(0);
        expect(movie.search).toHaveBeenLastCalledWith('harbour');
    });

    it('a new title search takes off the filters picked before, so the page and the results agree', async () => {
        movie.filter.mockResolvedValue({movies: [show], totalHits: 1});
        movie.search.mockResolvedValue([film]);
        render(<MemoryRouter><Search/></MemoryRouter>);
        fireEvent.click(screen.getByRole('button', {name: /Filters/}));
        const drama = screen.getByRole('button', {name: 'Drama'});
        fireEvent.click(drama);
        await screen.findAllByText('Harbour Show');
        searchFor('harbour');
        expect((await screen.findAllByText('Harbour Film')).length).toBeGreaterThan(0);
        expect(drama).toHaveAttribute('aria-pressed', 'false');
        expect(screen.queryAllByText('Harbour Show')).toHaveLength(0);
    });
});
