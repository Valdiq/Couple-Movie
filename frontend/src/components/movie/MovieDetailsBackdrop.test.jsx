import React from 'react';
import {describe, expect, it, vi} from 'vitest';
import {render, screen} from '@testing-library/react';

vi.mock('@/lib/AuthContext', () => ({
    useAuth: () => ({userFavorites: [], isAuthenticated: false, myCoupleMovieIds: [], user: null}),
}));
vi.mock('@/entities/Movie', () => ({Movie: {getDetails: vi.fn().mockResolvedValue(null)}}));
vi.mock('@/components/watch/WhereToWatch', () => ({default: () => null}));

import MovieDetails from './MovieDetails';

const FILM = {
    id: 'tt9910001', title: 'Static Orbit', year: '2017', runtime: '124 min', genre: 'Sci-Fi, Thriller, Drama',
    type: 'movie', imdb_rating: 8.2, plot: 'Two strangers share one long night.', poster: 'https://img.example.test/p.jpg',
};

// Round 4 example A: the film's own backdrop, a match badge when both partners picked it, one meta line, a glass plot box.
describe('MovieDetails film header (design C, Round 4 A)', () => {
    it('shows the vivid backdrop, the meta line and the plot box; no badge without a match', () => {
        render(<MovieDetails movie={FILM} isOpen onClose={() => {}}/>);
        const backdrop = screen.getByTestId('film-backdrop');
        expect(backdrop.querySelector('img').className).toContain('opacity-100');
        expect(screen.getByText('2017')).toBeInTheDocument();
        expect(screen.getByText('Sci-Fi, Thriller')).toBeInTheDocument();
        expect(screen.getByText('Two strangers share one long night.')).toBeInTheDocument();
        expect(screen.queryByText('Match')).not.toBeInTheDocument();
    });

    it('marks a mutual pick with the match badge', () => {
        render(<MovieDetails movie={{...FILM, is_match: true}} isOpen onClose={() => {}}/>);
        expect(screen.getByText('Match')).toBeInTheDocument();
    });

    it('a guest gets add-to-favourites as the primary action', () => {
        render(<MovieDetails movie={FILM} isOpen onClose={() => {}}/>);
        expect(screen.getByRole('button', {name: /add to favorites/i}).className).toContain('bg-primary');
    });
});
