import React from 'react';
import {beforeEach, describe, expect, it, vi} from 'vitest';
import {act, fireEvent, render, screen} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';
import {QueryClient, QueryClientProvider} from '@tanstack/react-query';

const interest = vi.hoisted(() => ({view: vi.fn(), press: vi.fn(), setNotify: vi.fn(), setAnswer: vi.fn()}));
vi.mock('@/services/planInterestService', () => ({planInterestService: interest}));
const auth = vi.hoisted(() => ({user: null}));
vi.mock('@/lib/AuthContext', () => ({useAuth: () => auth}));

import PlanPrompt from './PlanPrompt';
import {openPlanPrompt} from '@/lib/planPrompt';

const show = (detail) => {
    render(
        <QueryClientProvider client={new QueryClient()}>
            <MemoryRouter><PlanPrompt/></MemoryRouter>
        </QueryClientProvider>);
    act(() => openPlanPrompt(detail));
};

describe('PlanPrompt', () => {
    beforeEach(() => {
        vi.clearAllMocks();
        auth.user = {id: 1, email: 'ann@example.com', entitlements: {free: {favorites: 15, liveSwipeSessionsPerWeek: 2}}};
        interest.press.mockResolvedValue({emailMe: false, answer: null});
    });

    it('explains the limit, and asking for a plan thanks the person and emails only if they agree', async () => {
        interest.setNotify.mockResolvedValue({emailMe: true});
        show({limit: 'FAVORITES', plans: ['SOLO', 'DUO']});
        expect(screen.getByText('The free plan holds up to 15 films. With Solo or Duo there is no limit.')).toBeInTheDocument();
        expect(interest.view).toHaveBeenCalledWith('FAVORITES');
        fireEvent.click(screen.getByRole('button', {name: 'I want Duo for $9.99 a month'}));
        expect(await screen.findByRole('heading', {name: 'Thank you!'})).toBeInTheDocument();
        expect(interest.press).toHaveBeenCalledWith('DUO', 'MONTH', 'FAVORITES');
        const yes = await screen.findByRole('button', {name: 'Yes, let me know'});
        expect(interest.setNotify).not.toHaveBeenCalled();
        fireEvent.click(yes);
        expect(await screen.findByText("Thank you! We'll write to ann@example.com when paid plans open.")).toBeInTheDocument();
        expect(interest.setNotify).toHaveBeenCalledWith('DUO', true);
    });

    it.each([
        ['DUO', 'The free plan has 2 a week, and new ones arrive on Monday. With Duo there is no limit, for both of you.'],
        ['GROUP', 'The free plan has 2 a week, and new ones arrive on Monday. When the host has the Group plan, there is no limit for anyone in the group.'],
    ])('names the plan that lifts the limit in that space: %s', (plan, text) => {
        show({limit: 'LIVE_SWIPE', plans: [plan]});
        expect(screen.getByText(text)).toBeInTheDocument();
    });

    it('keeps the text when the answer could not be sent', async () => {
        interest.setAnswer.mockRejectedValue(new Error('down'));
        show({plan: 'SOLO', period: 'YEAR', source: null});
        const box = await screen.findByLabelText('What would you like to see in Solo?');
        fireEvent.change(box, {target: {value: 'Trailers'}});
        fireEvent.click(screen.getByRole('button', {name: 'Send'}));
        expect(await screen.findByRole('alert')).toHaveTextContent("That didn't work. Please try again.");
        expect(box).toHaveValue('Trailers');
    });

    it('shows the earlier answer', async () => {
        interest.press.mockResolvedValue({emailMe: true, answer: 'Trailers'});
        show({plan: 'DUO', period: 'MONTH', source: null});
        expect(await screen.findByLabelText('What would you like to see in Duo?')).toHaveValue('Trailers');
    });

    it('stays closed for signed-out visitors', () => {
        auth.user = null;
        show({limit: 'FAVORITES', plans: ['SOLO']});
        expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    });
});
