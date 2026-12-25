import React from 'react';
import {beforeEach, describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen, waitFor, within} from '@testing-library/react';
import {QueryClient, QueryClientProvider} from '@tanstack/react-query';

const service = vi.hoisted(() => ({users: vi.fn(), pause: vi.fn(), ban: vi.fn(), restore: vi.fn(), aiChat: vi.fn(), setAiChat: vi.fn()}));
vi.mock('@/services/safetyService', () => ({safetyService: service}));

import SafetyPanel from './SafetyPanel';

const person = (id, more = {}) => ({id, email: `p${id}@example.com`, joined: '2026-12-20T10:00:00Z', plan: 'FREE', aiQuestions: 3,
    aiPeriod: 'WEEK', status: 'ACTIVE', until: null, locked: false, ...more});
const page = {page: 0, pages: 1, total: 4, users: [person(1), person(2, {status: 'PAUSED', until: '2026-12-26T20:10:00Z'}),
    person(3, {status: 'BANNED', plan: 'DUO', aiPeriod: 'MONTH'}), person(4, {locked: true})]};
const open = () => render(
    <QueryClientProvider client={new QueryClient({defaultOptions: {queries: {retry: false}}})}><SafetyPanel/></QueryClientProvider>);
const row = (email) => screen.findByRole('row', {name: new RegExp(email)});

describe('Users and safety', () => {
    beforeEach(() => {
        Object.values(service).forEach((f) => f.mockReset().mockResolvedValue(undefined));
        service.users.mockResolvedValue(page);
        service.aiChat.mockResolvedValue(true);
    });

    it('lists people with what can be done for each', async () => {
        open();
        expect(await row('p1@')).toHaveTextContent('3 this week');
        expect(await row('p2@')).toHaveTextContent(/Paused until .*26/);
        expect(await row('p3@')).toHaveTextContent('3 this month');
        expect(within(await row('p3@')).getByRole('button', {name: 'Remove ban: p3@example.com'})).toBeInTheDocument();
        expect(within(await row('p4@')).queryByRole('button')).toBeNull();
    });

    it('asks first, then pauses for the chosen time', async () => {
        open();
        fireEvent.click(within(await row('p1@')).getByRole('button', {name: /Pause/}));
        const dialog = await screen.findByRole('alertdialog', {name: 'Pause p1@example.com?'});
        expect(service.pause).not.toHaveBeenCalled();
        fireEvent.click(within(dialog).getByRole('radio', {name: '7 days'}));
        fireEvent.click(within(dialog).getByRole('button', {name: 'Pause'}));
        await waitFor(() => expect(service.pause).toHaveBeenCalledWith(1, 7));
        await waitFor(() => expect(service.users).toHaveBeenCalledTimes(2));
        await waitFor(() => expect(screen.queryByRole('alertdialog')).toBeNull());
    });

    it('bans, and undoes a ban', async () => {
        open();
        fireEvent.click(within(await row('p2@')).getByRole('button', {name: /^Ban/}));
        fireEvent.click(within(await screen.findByRole('alertdialog')).getByRole('button', {name: 'Ban'}));
        await waitFor(() => expect(service.ban).toHaveBeenCalledWith(2));
        await waitFor(() => expect(screen.queryByRole('alertdialog')).toBeNull());
        fireEvent.click(within(await row('p3@')).getByRole('button', {name: /Remove ban/}));
        fireEvent.click(within(await screen.findByRole('alertdialog')).getByRole('button', {name: 'Remove ban'}));
        await waitFor(() => expect(service.restore).toHaveBeenCalledWith(3));
    });

    it('says so when a change did not work', async () => {
        service.ban.mockRejectedValue({response: {data: {message: "An admin account can't be paused or banned."}}});
        open();
        fireEvent.click(within(await row('p1@')).getByRole('button', {name: /^Ban/}));
        const dialog = await screen.findByRole('alertdialog');
        fireEvent.click(within(dialog).getByRole('button', {name: 'Ban'}));
        expect(await within(dialog).findByRole('alert')).toHaveTextContent("An admin account can't be paused or banned.");
    });

    it('searches after a short wait', async () => {
        open();
        await row('p1@');
        fireEvent.change(screen.getByRole('searchbox', {name: 'Search by email or number'}), {target: {value: ' p1 '}});
        await waitFor(() => expect(service.users).toHaveBeenLastCalledWith('p1', 0));
        expect(service.users).toHaveBeenCalledTimes(2);
    });

    it('switches the AI chat off', async () => {
        service.setAiChat.mockResolvedValue(false);
        open();
        const chat = await screen.findByRole('switch', {name: 'AI chat'});
        expect(chat).toBeChecked();
        fireEvent.click(chat);
        await waitFor(() => expect(chat).not.toBeChecked());
        expect(service.setAiChat.mock.calls[0][0]).toBe(false);
    });
});
