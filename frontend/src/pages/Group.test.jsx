import React from 'react';
import {describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';

// R-11: the list items carry their own row id in `id`; the details must always get the film's imdbId.
const group = vi.hoisted(() => ({
    id: 5, groupKey: 'GK', name: 'Film club', ownerId: 2, members: [{userId: 1, username: 'me'}],
    movies: [
        {id: 101, imdbId: 'tt0000001', title: 'First', poster: 'https://img.test/1.jpg', watchStatus: 'WATCHLIST', addedByUserId: 1},
        {id: 102, imdbId: 'tt0000002', title: 'Second', watchStatus: 'WATCHLIST', addedByUserId: 1},
        {id: 103, imdbId: 'tt0000003', title: 'Third', watchStatus: 'WATCHLIST', addedByUserId: 1},
    ],
}));
vi.mock('@/lib/AuthContext', () => ({useAuth: () => ({user: {id: 1}, userGroup: null, refreshGroup: vi.fn()})}));
vi.mock('@/components/ui/use-toast', () => ({useToast: () => ({toast: vi.fn()})}));
vi.mock('@/services/watchGroupService', () => ({
    watchGroupService: {getMyGroups: vi.fn(async () => [group]), getMyInvitations: vi.fn(async () => [])},
}));
vi.mock('@/entities/Movie', () => ({Movie: {getGroupRecommendations: vi.fn(async () => [])}}));
vi.mock('@/components/movie/MovieDetails', () => ({
    default: ({movie, isOpen, onNext, onPrevious}) => (isOpen ? (
        <div>
            <output data-testid="details-id">{movie.id}</output>
            {onPrevious && <button onClick={onPrevious}>prev film</button>}
            {onNext && <button onClick={onNext}>next film</button>}
        </div>
    ) : null),
}));
vi.mock('@/components/taste/CompatibilityPanel', () => ({default: () => null}));
vi.mock('@/components/surprise/SurpriseMe', () => ({default: () => null}));
vi.mock('@/components/vote/GroupVote', () => ({default: () => null}));
vi.mock('@/components/nights/MovieNights', () => ({default: () => null}));
vi.mock('@/components/wrapped/WrappedEntry', () => ({default: () => null}));
vi.mock('@/components/sealed/SealedRating', () => ({default: () => null, useSealedRatings: () => ({})}));

import Group from './Group';

describe('Group watchlist details arrows (R-11)', () => {
    it('passes the film imdbId, not the list row id, when switching films with the arrows', async () => {
        render(<MemoryRouter><Group/></MemoryRouter>);
        fireEvent.click(await screen.findByAltText('First'));
        expect(screen.getByTestId('details-id')).toHaveTextContent('tt0000001');

        fireEvent.click(screen.getByRole('button', {name: 'next film'}));
        expect(screen.getByTestId('details-id')).toHaveTextContent('tt0000002');
        fireEvent.click(screen.getByRole('button', {name: 'next film'}));
        expect(screen.getByTestId('details-id')).toHaveTextContent('tt0000003');
        fireEvent.click(screen.getByRole('button', {name: 'prev film'}));
        expect(screen.getByTestId('details-id')).toHaveTextContent('tt0000002');
    });
});
