import React from 'react';
import {describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';

const preview = vi.hoisted(() => vi.fn());
const confirm = vi.hoisted(() => vi.fn());
vi.mock('@/services/importService', () => ({importService: {preview, confirm}}));
const authValue = vi.hoisted(() => ({user: {id: 1}, isLoading: false, refreshUser: vi.fn()}));
vi.mock('@/lib/AuthContext', () => ({useAuth: () => authValue}));

import ImportHistory from './ImportHistory';

const PREVIEW = {
    id: 'abc',
    totals: {rows: 4, invalid: 1, films: 4, matched: 2, ambiguous: 1, notFound: 1, alreadyInList: 0, newFilms: 2},
    plan: {favoritesLimit: 15, inList: 14, room: 1},
    matched: [
        {id: 0, title: 'Glass Meadow', year: 2023, watched: true, rating: 4.5, imdbId: 'tt1', matchedTitle: 'Glass Meadow', matchedYear: '2023'},
        {id: 1, title: 'Salt', year: 2019, watched: false, rating: null, imdbId: 'tt2', matchedTitle: 'Salt', matchedYear: '2019'},
    ],
    ambiguous: [{id: 2, title: 'Northern Orchard', year: 1998, watched: true, options: [
        {imdbId: 'tt3', title: 'Northern Orchard', year: '1998'}, {imdbId: 'tt4', title: 'Northern Orchard', year: '1999'}],
        suggested: 'tt4'}],
    notFound: [{id: 3, title: 'Nowhere Film', year: 1950, watched: false}],
};

const renderPage = () => render(<MemoryRouter><ImportHistory/></MemoryRouter>);

const upload = () => {
    const input = screen.getByLabelText('Export file');
    fireEvent.change(input, {target: {files: [new File(['x'], 'ratings.csv', {type: 'text/csv'})]}});
    fireEvent.click(screen.getByRole('button', {name: 'Check the file'}));
};

describe('ImportHistory', () => {
    it('previews, explains the free limit, sends the picks and shows what was skipped', async () => {
        preview.mockResolvedValueOnce(PREVIEW);
        confirm.mockResolvedValueOnce({added: 1, updated: 0, unchanged: 0, skippedByLimit: 1, favoritesLimit: 15,
            notImported: 1, skippedTitles: ['Salt']});
        renderPage();
        upload();

        expect(await screen.findByText('What we found')).toBeInTheDocument();
        expect(screen.getByRole('note')).toHaveTextContent(/up to 15 films.*1 more fit/);
        expect(screen.getByLabelText('Northern Orchard (1999)')).toBeChecked();
        fireEvent.click(screen.getByLabelText('Northern Orchard (1998)'));
        fireEvent.click(screen.getByRole('button', {name: 'Import'}));

        expect(await screen.findByText('Import finished')).toBeInTheDocument();
        expect(confirm).toHaveBeenCalledWith('abc', {2: 'tt3'});
        expect(authValue.refreshUser).toHaveBeenCalled();
        expect(screen.getByText(/so these were skipped/)).toBeInTheDocument();
        expect(screen.getByText('Salt')).toBeInTheDocument();
    });

    it('lets the user skip an ambiguous film', async () => {
        preview.mockResolvedValueOnce(PREVIEW);
        confirm.mockResolvedValueOnce({added: 2, updated: 0, unchanged: 0, skippedByLimit: 0, favoritesLimit: null,
            notImported: 2, skippedTitles: []});
        renderPage();
        upload();
        fireEvent.click(await screen.findByLabelText('Skip this film'));
        fireEvent.click(screen.getByRole('button', {name: 'Import'}));
        expect(await screen.findByText('Import finished')).toBeInTheDocument();
        expect(confirm).toHaveBeenCalledWith('abc', {2: ''});
    });

    it('shows the server error for an unsupported file', async () => {
        preview.mockRejectedValueOnce({response: {status: 400, data: {code: 'IMPORT_UNSUPPORTED_FILE', message: 'This is not a Letterboxd or IMDb export.'}}});
        renderPage();
        upload();
        expect(await screen.findByRole('alert')).toHaveTextContent('This is not a Letterboxd or IMDb export.');
    });
});
