import React from 'react';
import {describe, expect, it} from 'vitest';
import {render, screen} from '@testing-library/react';
import {TmdbNotice, TranslationCredit} from './TmdbCredit';

describe('TMDB attribution (F-13)', () => {
    it('shows the not-endorsed notice with a link to TMDB', () => {
        render(<TmdbNotice/>);
        expect(screen.getByText(/not endorsed or certified by TMDB/)).toBeInTheDocument();
        expect(screen.getByRole('link', {name: 'themoviedb.org'})).toHaveAttribute('href', 'https://www.themoviedb.org/');
    });

    it('credits TMDB for TMDB translations', () => {
        render(<TranslationCredit source="TMDB"/>);
        expect(screen.getByText(/Translation:/)).toBeInTheDocument();
        expect(screen.getByRole('link', {name: 'TMDB'})).toHaveAttribute('rel', 'noopener noreferrer');
    });

    it('marks machine-translated plots', () => {
        render(<TranslationCredit source="AI"/>);
        expect(screen.getByText('Plot machine-translated.')).toBeInTheDocument();
    });

    it('shows nothing for English data', () => {
        const {container} = render(<TranslationCredit source={undefined}/>);
        expect(container).toBeEmptyDOMElement();
    });
});
