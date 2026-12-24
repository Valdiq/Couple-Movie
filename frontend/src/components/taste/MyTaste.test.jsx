import React from 'react';
import {describe, expect, it, vi} from 'vitest';
import {render, screen} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';

const me = vi.hoisted(() => vi.fn());
vi.mock('@/services/tasteService', () => ({tasteService: {me}}));
vi.mock('@/lib/AuthContext', () => ({useAuthUser: () => ({id: 1})}));

import MyTaste from './MyTaste';
import {mostCommonGenre} from '@/pages/Favorites';

const show = () => render(<MemoryRouter><MyTaste films="a"/></MemoryRouter>);
const REPORT = {status: 'READY', films: 12, minFilms: 5, unlocked: true, unlockPlan: 'SOLO', profile: null, preview: null};

describe('My taste on the Favorites page', () => {
    it('shows the full profile', async () => {
        me.mockResolvedValue({...REPORT, profile: {genres: [{key: 'Drama', percent: 40}], decades: [{key: '1990s', percent: 60}],
            directors: [{name: 'Ada Reel', films: 3}], actors: [], changes: [{genre: 'Drama', before: 20, now: 45}, {genre: 'Comedy', before: 30, now: 10}]}});
        show();
        expect(await screen.findByText('Ada Reel')).toBeInTheDocument();
        expect(screen.getByText('3 films')).toBeInTheDocument();
        expect(screen.getByText('1990s')).toBeInTheDocument();
        expect(screen.getByText('More Drama: from 20% to 45%')).toBeInTheDocument();
        expect(screen.getByText('Less Comedy: from 30% to 10%')).toBeInTheDocument();
        expect(screen.queryByRole('link', {name: 'See the plans'})).toBeNull();
    });

    it('gives the free plan one fact and the way to the plans', async () => {
        me.mockResolvedValue({...REPORT, unlocked: false, preview: {topDecade: '1990s', directors: 4, actors: 5, changes: 1}});
        show();
        expect(await screen.findByText('Your favourite era: 1990s')).toBeInTheDocument();
        expect(screen.getByRole('link', {name: 'See the plans'})).toHaveAttribute('href', '/Pricing?from=TASTE');
    });

    it('says how many films are missing', async () => {
        me.mockResolvedValue({...REPORT, status: 'COLD_START', films: 2});
        show();
        expect(await screen.findByText(/Save at least 5 films .* You have 2 so far/)).toBeInTheDocument();
    });

    it('the top genre counts films, not mentions', () => {
        expect(mostCommonGenre([{genre: 'Drama, Comedy'}, {genre: 'Comedy'}, {genre: 'N/A'}, {}])).toBe('Comedy');
        expect(mostCommonGenre([])).toBeNull();
    });
});
