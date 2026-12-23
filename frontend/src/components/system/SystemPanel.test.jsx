import React from 'react';
import {act, fireEvent, render, screen, within} from '@testing-library/react';
import {QueryClient, QueryClientProvider} from '@tanstack/react-query';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';

const status = vi.hoisted(() => vi.fn());
vi.mock('@/services/systemService', () => ({systemService: {status}}));

import SystemPanel, {PAUSE_AFTER_MS, REFRESH_MS} from './SystemPanel';

const service = (environment, extra) => ({
    environment, requests: 1520, clientErrors: 12, serverErrors: 0, p50Ms: 140, p95Ms: 2300, serversNow: 0, serverHours: 6.25,
    points: [{end: '2026-12-23T17:00:00Z', requests: 20, serverErrors: 0}, {end: '2026-12-23T18:00:00Z', requests: 40, serverErrors: 3}], ...extra,
});
const amount = (cost, credits = 0) => ({cost, credits});
const used = (used, limit) => ({used, limit});
const DATA = {
    range: 'DAY',
    traffic: {state: 'OK', data: [service('production', {serverErrors: 3, serversNow: 1}), service('staging')]},
    costs: {state: 'OK', data: {
        currency: 'EUR', month: {BACKEND: amount(3.5, -1), AI: amount(0.25), BACKUPS: amount(0.02), OTHER: amount(0.4)},
        backendByEnv: {production: amount(3), staging: amount(0.5)}, services: {}, exportedAt: '2026-12-23T12:00:00Z',
        days: [{day: '2026-12-22', costs: {BACKEND: 1}}, {day: '2026-12-23', costs: {BACKEND: 2.5, AI: 0.25}}],
    }},
    ai: {state: 'OK', data: {tokensToday: 2_800_000, dailyLimit: 3_000_000, today: [{model: 'flash', calls: 3, usd: 2.64}],
        month: [{model: 'flash', calls: 9, usd: 4}, {model: 'new-model', calls: 1, usd: null}], days: [{day: '2026-12-23', calls: 3, usd: 2.64}]}},
    databases: {
        production: {state: 'OK', data: {computeHours: used(8, 100), storageBytes: used(455e6, 1e9), transferBytes: used(1.2e9, 5e9), resetsAt: '2027-01-01T00:00:00Z'}},
        staging: {state: 'NO_ACCESS', data: null},
    },
    uptime: {state: 'OK', data: [{name: 'Site', url: 'a', status: 'UP', since: '2026-12-20T10:00:00Z', percent7: 99.5, percent30: 99.9},
        {name: 'Server', url: 'b', status: 'PAUSED', since: null, percent7: null, percent30: null}]},
};

const open = () => render(<QueryClientProvider client={new QueryClient({defaultOptions: {queries: {retry: false}}})}><SystemPanel/></QueryClientProvider>);
const region = (name) => screen.getByRole('region', {name});

describe('System tab', () => {
    beforeEach(() => {
        status.mockReset();
        status.mockResolvedValue(DATA);
    });
    afterEach(() => vi.useRealTimers());

    it('shows every source', async () => {
        open();
        await screen.findByRole('heading', {name: 'Traffic'});
        expect(within(region('Traffic')).getByText('Asleep')).toBeInTheDocument();
        expect(within(region('Traffic')).getAllByText('140 ms')).toHaveLength(2);
        const costs = within(region('Costs'));
        expect(costs.getByText('€3.17')).toBeInTheDocument();
        expect(costs.getByText('€4.17 before €1.00 of Google credits')).toBeInTheDocument();
        expect(costs.getByText('Production: €3.00 · Staging: €0.50')).toBeInTheDocument();
        expect(screen.getByRole('meter', {name: 'Daily AI limit'})).toHaveAttribute('aria-valuenow', '93');
        expect(within(region('AI use')).getByText('93.3% used, almost at the limit')).toBeInTheDocument();
        expect(within(region('AI use')).getByText('no price set')).toBeInTheDocument();
        expect(within(region('Database')).getByText('8 of 100 h')).toBeInTheDocument();
        expect(within(region('Database')).getByText('455 MB of 1 GB')).toBeInTheDocument();
        expect(within(region('Database')).getByText(/refused access/)).toBeInTheDocument();
        expect(within(region('Is it up?')).getByText('Paused')).toBeInTheDocument();
    });

    it('says why a source has no numbers and keeps the rest', async () => {
        status.mockResolvedValue({...DATA, costs: {state: 'WAITING', data: null}, uptime: {state: 'OFF', data: null}, databases: {}});
        open();
        await screen.findByRole('heading', {name: 'Costs'});
        expect(within(region('Costs')).getByText(/Google is still preparing/)).toBeInTheDocument();
        expect(within(region('Is it up?')).getByText('Not connected yet.')).toBeInTheDocument();
        expect(within(region('Database')).getByText('Not connected yet.')).toBeInTheDocument();
        expect(within(region('Traffic')).getAllByText('1,520')).toHaveLength(2);
    });

    it('does not show a storage of zero before Neon has measured it', async () => {
        const data = {computeHours: used(0.5, 100), storageBytes: used(0, 1e9), transferBytes: used(0, 5e9), resetsAt: null};
        status.mockResolvedValue({...DATA, databases: {staging: {state: 'OK', data}}});
        open();
        await screen.findByRole('heading', {name: 'Database'});
        expect(within(region('Database')).getByText("Neon hasn't measured this yet")).toBeInTheDocument();
        expect(screen.queryByRole('meter', {name: 'Storage'})).not.toBeInTheDocument();
        expect(screen.getByRole('meter', {name: 'Data sent out'})).toBeInTheDocument();
    });

    it('reads a bar with the arrow keys', async () => {
        open();
        const chart = await screen.findByRole('img', {name: /^Cost per day/});
        fireEvent.keyDown(chart, {key: 'ArrowLeft'});
        expect(within(region('Costs')).getByText('€2.50', {selector: 'strong'})).toBeInTheDocument();
        fireEvent.keyDown(chart, {key: 'ArrowLeft'});
        expect(within(region('Costs')).getByText('€1.00', {selector: 'strong'})).toBeInTheDocument();
    });

    it('asks again for another time range and offers a retry after an error', async () => {
        open();
        await screen.findByRole('heading', {name: 'Traffic'});
        fireEvent.click(screen.getByRole('button', {name: '7 days'}));
        expect(status).toHaveBeenLastCalledWith('WEEK');
        status.mockRejectedValue(new Error('down'));
        fireEvent.click(screen.getByRole('button', {name: '1 hour'}));
        expect(await screen.findByRole('alert')).toHaveTextContent("Couldn't load the numbers");
    });

    it('stops refreshing after ten minutes, so a forgotten tab lets the database sleep', async () => {
        vi.useFakeTimers();
        open();
        await act(() => vi.advanceTimersByTimeAsync(REFRESH_MS + 100));
        expect(status).toHaveBeenCalledTimes(2);
        await act(() => vi.advanceTimersByTimeAsync(PAUSE_AFTER_MS));
        const calls = status.mock.calls.length;
        expect(screen.getByText('Paused to save free server hours')).toBeInTheDocument();
        await act(() => vi.advanceTimersByTimeAsync(PAUSE_AFTER_MS));
        expect(status).toHaveBeenCalledTimes(calls);
        fireEvent.click(screen.getByRole('button', {name: 'Refresh now'}));
        await act(() => vi.advanceTimersByTimeAsync(100));
        expect(status).toHaveBeenCalledTimes(calls + 1);
    });
});
