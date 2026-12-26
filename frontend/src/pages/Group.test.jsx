import React from 'react';
import {describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen, within} from '@testing-library/react';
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
const auth = vi.hoisted(() => ({user: {id: 1}}));
vi.mock('@/lib/AuthContext', () => ({
    useAuth: () => ({user: auth.user, userGroup: null, refreshGroup: vi.fn()}),
    useAuthUser: () => auth.user,
}));
const plans = vi.hoisted(() => vi.fn(async () => ({free: {groupMembers: 6}, group: {includedSlots: 6, maxSlots: 10}})));
vi.mock('@/services/subscriptionService', () => ({subscriptionService: {getPlans: plans}}));
// Stable like the real hook: a new toast per render would reload the group on every render.
const toast = vi.hoisted(() => ({toast: vi.fn()}));
vi.mock('@/components/ui/use-toast', () => ({useToast: () => toast}));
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

import {watchGroupService} from '@/services/watchGroupService';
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

describe('Group member limit (R-16) and layout (R-15)', () => {
    it('counts members against the limit from the API, not a fixed 7', async () => {
        auth.user = {id: 1, entitlements: {group: {maxMembers: 9}}};
        render(<MemoryRouter><Group/></MemoryRouter>);
        expect(await screen.findByText('1/9')).toBeInTheDocument();
        expect(screen.getByText(/in a group of up to 9 people/)).toBeInTheDocument();
        expect(screen.queryByText(/7/)).not.toBeInTheDocument();
        auth.user = {id: 1};
    });

    it('falls back to the configured free group size when the user has no limit yet', async () => {
        render(<MemoryRouter><Group/></MemoryRouter>);
        expect(await screen.findByText('1/6')).toBeInTheDocument();
    });

    it('shows the four list tabs in one tab bar and switches with the keyboard', async () => {
        render(<MemoryRouter><Group/></MemoryRouter>);
        const bar = await screen.findByRole('tablist', {name: 'Group Watchlist'});
        const tabs = within(bar).getAllByRole('tab');
        expect(tabs.map((t) => t.textContent)).toEqual(['All(3)', 'Watchlist(3)', 'Watched(0)', 'Group Recommendations']);
        expect(tabs[0]).toHaveAttribute('aria-selected', 'true');
        fireEvent.keyDown(bar, {key: 'ArrowRight'});
        expect(within(bar).getByRole('tab', {name: /Watchlist/})).toHaveAttribute('aria-selected', 'true');
    });
});

describe('Group page without an answer from the server', () => {
    it('offers a retry instead of the forms to create or join a group', async () => {
        watchGroupService.getMyGroups.mockRejectedValueOnce(new Error('Network Error'));
        render(<MemoryRouter><Group/></MemoryRouter>);
        expect(await screen.findByText("Can't reach the server")).toBeInTheDocument();
        fireEvent.click(screen.getByRole('button', {name: /try again/i}));
        expect(await screen.findByAltText('First')).toBeInTheDocument();
    });
});
