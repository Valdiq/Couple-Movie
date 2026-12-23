import React from 'react';
import {fireEvent, render, screen} from '@testing-library/react';
import {describe, expect, it} from 'vitest';
import Poster from './Poster';

describe('Poster', () => {
    it.each([undefined, '', 'N/A'])('shows the popcorn when the film has no poster (%s)', (src) => {
        render(<Poster src={src} alt="Dune"/>);
        expect(screen.getByTestId('poster-placeholder')).toBeInTheDocument();
    });

    it('swaps a broken poster link for the popcorn', () => {
        render(<Poster src="https://example.invalid/x.jpg" alt="Dune"/>);
        fireEvent.error(screen.getByRole('img', {name: 'Dune'}));
        expect(screen.getByTestId('poster-placeholder')).toBeInTheDocument();
    });
});
