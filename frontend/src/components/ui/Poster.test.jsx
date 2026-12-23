import React from 'react';
import {fireEvent, render, screen} from '@testing-library/react';
import {beforeEach, describe, expect, it, vi} from 'vitest';

const api = vi.hoisted(() => ({getPoster: vi.fn()}));
vi.mock('@/services/movieService', () => ({movieService: api}));

import Poster from './Poster';

const FRESH = 'https://image.tmdb.org/t/p/w500/fresh.jpg';

describe('Poster', () => {
    beforeEach(() => api.getPoster.mockReset());

    it.each([undefined, '', 'N/A'])('shows the popcorn when the film has no poster (%s)', (src) => {
        render(<Poster src={src} alt="Dune"/>);
        expect(screen.getByTestId('poster-placeholder')).toBeInTheDocument();
        expect(api.getPoster).not.toHaveBeenCalled();
    });

    it('shows a working poster straight away and asks for nothing', () => {
        render(<Poster src="http://m.media-amazon.com/a.jpg" imdbId="tt1" alt="Dune"/>);
        expect(screen.getByRole('img', {name: 'Dune'})).toHaveAttribute('src', 'https://m.media-amazon.com/a.jpg');
        expect(api.getPoster).not.toHaveBeenCalled();
    });

    it('gets a poster for a film without one, once for all its cards', async () => {
        api.getPoster.mockResolvedValue(FRESH);
        render(<><Poster src="N/A" imdbId="tt2" alt="Dune"/><Poster imdbId="tt2" alt="Dune"/></>);
        const images = await screen.findAllByRole('img', {name: 'Dune'});
        expect(images.map((i) => i.getAttribute('src'))).toEqual([FRESH, FRESH]);
        expect(api.getPoster).toHaveBeenCalledTimes(1);
    });

    it('replaces a link that does not load, and shows the popcorn if the new one fails too', async () => {
        api.getPoster.mockResolvedValue(FRESH);
        render(<Poster src="https://example.invalid/x.jpg" imdbId="tt3" alt="Dune"/>);
        fireEvent.error(screen.getByRole('img', {name: 'Dune'}));
        expect(screen.getByTestId('poster-placeholder')).toBeInTheDocument();
        const image = await screen.findByRole('img', {name: 'Dune'});
        expect(image).toHaveAttribute('src', FRESH);
        fireEvent.error(image);
        expect(screen.getByTestId('poster-placeholder')).toBeInTheDocument();
    });

    it('keeps the popcorn when nobody has a poster', async () => {
        api.getPoster.mockResolvedValue(null);
        render(<Poster imdbId="tt4" alt="Dune"/>);
        await vi.waitFor(() => expect(api.getPoster).toHaveBeenCalled());
        expect(screen.getByTestId('poster-placeholder')).toBeInTheDocument();
    });
});
