import React from 'react';
import {describe, expect, it} from 'vitest';
import {fireEvent, render, screen} from '@testing-library/react';
import FilmBackdrop, {backdropUrl} from './FilmBackdrop';

const img = () => screen.getByTestId('film-backdrop').querySelector('img');

describe('FilmBackdrop (design C, P5.4)', () => {
    it('prefers a TMDB backdrop, then the poster, and ignores N/A or non-https values', () => {
        expect(backdropUrl({backdrop: 'https://image.tmdb.org/t/p/w1280/b.jpg', poster: 'https://x/p.jpg'}))
            .toBe('https://image.tmdb.org/t/p/w1280/b.jpg');
        expect(backdropUrl({poster: 'https://m.media-amazon.com/p.jpg'})).toBe('https://m.media-amazon.com/p.jpg');
        expect(backdropUrl({poster: 'N/A'})).toBeNull();
        expect(backdropUrl({backdrop: 'javascript:alert(1)', poster: ''})).toBeNull();
        expect(backdropUrl(null)).toBeNull();
    });

    it('is decorative: hidden from assistive tech, empty alt, fades in only once loaded', () => {
        render(<FilmBackdrop film={{poster: 'https://m.media-amazon.com/p.jpg'}}/>);
        expect(screen.getByTestId('film-backdrop')).toHaveAttribute('aria-hidden', 'true');
        expect(img()).toHaveAttribute('alt', '');
        expect(img()).toHaveAttribute('data-state', 'loading');
        fireEvent.load(img());
        expect(img()).toHaveAttribute('data-state', 'loaded');
    });

    it('falls back to the gradient when the image fails or there is none', () => {
        render(<FilmBackdrop film={{poster: 'https://m.media-amazon.com/broken.jpg'}}/>);
        fireEvent.error(img());
        expect(img()).toBeNull();
        expect(screen.getByTestId('film-backdrop').children.length).toBeGreaterThan(0);
    });

    it('renders only the gradient without an image', () => {
        render(<FilmBackdrop film={{title: 'No art'}}/>);
        expect(img()).toBeNull();
    });

    it('vivid (film details) keeps the image at full strength; the default stays dimmed for cards', () => {
        const {unmount} = render(<FilmBackdrop film={{poster: 'https://m.media-amazon.com/p.jpg'}} vivid/>);
        expect(img().className).toContain('data-[state=loaded]:opacity-100');
        expect(img().className).not.toContain('brightness-75');
        unmount();
        render(<FilmBackdrop film={{poster: 'https://m.media-amazon.com/p.jpg'}}/>);
        expect(img().className).toContain('brightness-75');
    });
});
