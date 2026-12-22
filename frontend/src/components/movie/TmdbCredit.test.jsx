import React from 'react';
import {describe, expect, it} from 'vitest';
import {render, screen} from '@testing-library/react';
import {TranslationCredit} from './TmdbCredit';

describe('TMDB attribution (F-13)', () => {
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
