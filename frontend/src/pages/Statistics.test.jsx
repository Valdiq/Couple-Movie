import React from 'react';
import {beforeEach, describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen, within} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';
import {QueryClient, QueryClientProvider} from '@tanstack/react-query';

const statistics = vi.hoisted(() => vi.fn());
vi.mock('@/services/planInterestService', () => ({planInterestService: {statistics}}));
const system = vi.hoisted(() => vi.fn());
vi.mock('@/services/systemService', () => ({systemService: {status: system}}));
const auth = vi.hoisted(() => ({user: null}));
vi.mock('@/lib/AuthContext', () => ({useAuth: () => auth}));

import Statistics from './Statistics';

const DATA = {
    countingSince: '2026-12-21',
    weeks: [{start: '2026-12-21', newUsers: 4, activePeople: 9, couples: 3, returningCouples: 2, reachedLimit: 5,
        sawPrices: 6, pressed: 1, presses: {'DUO:MONTH': 1}, unlocked: 1, leftEmail: 1}],
    sources: [{source: 'FAVORITES', pressed: 1, reached: 5}, {source: null, pressed: 0, reached: null}],
    answers: [{plan: 'DUO', text: 'Trailers', at: '2026-12-23T10:00:00'}],
    emails: [{email: 'ann@example.com', plans: ['DUO'], since: '2026-12-23T10:00:00'}],
};
const open = () => render(
    <QueryClientProvider client={new QueryClient({defaultOptions: {queries: {retry: false}}})}>
        <MemoryRouter><Statistics/></MemoryRouter>
    </QueryClientProvider>);

describe('Statistics page', () => {
    beforeEach(() => {
        statistics.mockReset().mockResolvedValue(DATA);
        auth.user = {id: 1, role: 'ADMIN'};
    });

    it('is "not found" for everyone but the owner, without asking the server', () => {
        auth.user = {id: 2, role: 'USER'};
        open();
        expect(screen.getByText('Page Not Found')).toBeInTheDocument();
        expect(statistics).not.toHaveBeenCalled();
    });

    it('shows the week, the plans people asked for, their answers and emails', async () => {
        open();
        expect(await screen.findByTestId('tile-newUsers')).toHaveTextContent('4');
        expect(within(screen.getByRole('row', {name: /Duo, monthly/})).getByRole('cell')).toHaveTextContent('1');
        expect(within(screen.getByRole('row', {name: /Solo, yearly/})).getByRole('cell')).toHaveTextContent('0');
        expect(screen.getByRole('row', {name: /Favourites limit/})).toHaveTextContent('5');
        expect(screen.getByText('Trailers')).toBeInTheDocument();
        expect(screen.getByRole('cell', {name: 'ann@example.com'})).toBeInTheDocument();
    });

    it('can leave out the owner, and offers a retry on errors', async () => {
        open();
        await screen.findByTestId('tile-newUsers');
        statistics.mockRejectedValueOnce(new Error('down'));
        fireEvent.click(screen.getByRole('checkbox', {name: 'Leave out my own account'}));
        await vi.waitFor(() => expect(statistics).toHaveBeenLastCalledWith(true));
        fireEvent.click(await screen.findByRole('button', {name: 'Try again'}));
        expect(await screen.findByTestId('tile-newUsers')).toBeInTheDocument();
    });

    it('asks for the system numbers only once their tab is open', async () => {
        system.mockReset().mockResolvedValue({range: 'DAY', databases: {}});
        open();
        await screen.findByTestId('tile-newUsers');
        expect(system).not.toHaveBeenCalled();
        fireEvent.keyDown(screen.getByRole('tab', {name: 'Statistics'}), {key: 'ArrowRight'});
        expect(await screen.findByRole('heading', {name: 'Costs'})).toBeInTheDocument();
        expect(screen.getByRole('tab', {name: 'System'})).toHaveAttribute('aria-selected', 'true');
        expect(system).toHaveBeenCalledWith('DAY');
        expect(screen.queryByTestId('tile-newUsers')).not.toBeInTheDocument();
    });
});
