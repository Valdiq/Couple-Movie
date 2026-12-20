import React from 'react';
import {describe, expect, it, vi} from 'vitest';
import {render, screen} from '@testing-library/react';
import i18n from '@/i18n';

vi.mock('@/lib/AuthContext', () => ({
    useAuth: () => ({userFavorites: [], isAuthenticated: false, myCoupleMovieIds: [], user: null}),
}));
vi.mock('@/entities/Movie', () => ({Movie: {getDetails: vi.fn().mockResolvedValue(null)}}));

import MovieCard from './MovieCard';
import MovieDetails, {seriesStatusText} from './MovieDetails';

const SERIES = {
    id: 'tt8000001', title: 'Night Harbour', year: '2015–2019', type: 'series', genre: 'Drama',
    seasons: 4, episodes: 40, series_status: 'Ended', networks: 'HBO, Sky',
};

describe('F-10 series in the UI', () => {
    it('a card marks a series and leaves films alone', () => {
        const {rerender} = render(<MovieCard movie={SERIES}/>);
        expect(screen.getByText('Series')).toBeInTheDocument();
        rerender(<MovieCard movie={{...SERIES, type: 'movie', title: 'A Film'}}/>);
        expect(screen.queryByText('Series')).not.toBeInTheDocument();
    });

    it('details show seasons, episodes, status and networks', async () => {
        render(<MovieDetails movie={SERIES} isOpen onClose={() => {}}/>);
        expect(await screen.findByText('4 seasons · 40 episodes')).toBeInTheDocument();
        expect(screen.getByText('Ended')).toBeInTheDocument();
        expect(screen.getByText('HBO, Sky')).toBeInTheDocument();
        expect(screen.getByText('Networks')).toBeInTheDocument();
    });

    it('statuses are translated and unknown ones shown as TMDB wrote them', async () => {
        await i18n.loadLanguages(['pl', 'uk']);
        await i18n.loadNamespaces('movie');
        const t = i18n.getFixedT('pl', 'movie');
        expect(seriesStatusText('Returning Series', t)).toBe('Wciąż emitowany');
        expect(seriesStatusText('Something New', t)).toBe('Something New');
        expect(i18n.getFixedT('pl', 'movie')('series.seasons', {count: 5})).toBe('5 sezonów');
        expect(i18n.getFixedT('uk', 'movie')('series.seasons', {count: 2})).toBe('2 сезони');
    });
});
