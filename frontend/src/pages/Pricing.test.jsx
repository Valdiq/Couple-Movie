import React from 'react';
import {beforeEach, describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen, within} from '@testing-library/react';
import {MemoryRouter} from 'react-router-dom';
import {QueryClient, QueryClientProvider} from '@tanstack/react-query';

const subs = vi.hoisted(() => ({getPlans: vi.fn(), createCheckoutSession: vi.fn(), createPortalSession: vi.fn(), startTrial: vi.fn()}));
vi.mock('@/services/subscriptionService', () => ({subscriptionService: subs}));
const auth = vi.hoisted(() => ({user: null, refreshUser: vi.fn()}));
vi.mock('@/lib/AuthContext', () => ({useAuth: () => auth}));

const interest = vi.hoisted(() => ({view: vi.fn()}));
vi.mock('@/services/planInterestService', () => ({planInterestService: interest}));

import Pricing from './Pricing';
import {onPlanPrompt} from '@/lib/planPrompt';

// The shape of GET /api/v1/plans (PlanLimitsProperties); Solo's chat cap differs so the test proves it is read.
const PLANS = {
    free: {favorites: 15, coupleList: 15, aiSearchPerDay: 3, surpriseMePerDay: 3, aiChatPerWeek: 3,
        liveSwipeSessionsPerWeek: 2, liveSwipeCardsPerSession: 30, groupMembers: 7},
    solo: {aiChatPerMonth: 333}, duo: {aiChatPerMonth: 600},
    group: {aiChatPerMonth: 1000, includedSlots: 6, maxSlots: 10}, trialDays: 7, paymentsOpen: false,
};

const open = (url = '/Pricing') => render(
    <QueryClientProvider client={new QueryClient({defaultOptions: {queries: {retry: false}}})}>
        <MemoryRouter initialEntries={[url]}><Pricing/></MemoryRouter>
    </QueryClientProvider>);

const card = async (name) => (await screen.findByRole('heading', {level: 2, name})).closest('section');

describe('Pricing page (P4.4)', () => {
    beforeEach(() => {
        vi.clearAllMocks();
        subs.getPlans.mockResolvedValue(PLANS);
        auth.user = null;
    });

    it('shows the four plans with monthly and yearly prices, signed out', async () => {
        open();
        expect(await screen.findByTestId('price-solo')).toHaveTextContent('$5.99');
        expect(screen.getByTestId('price-duo')).toHaveTextContent('$9.99');
        expect(screen.getByTestId('price-group')).toHaveTextContent('$19.99');
        expect(screen.getByTestId('price-free')).toHaveTextContent('$0.00');

        fireEvent.click(screen.getByRole('button', {name: /yearly/i}));
        expect(screen.getByRole('button', {name: /yearly/i})).toHaveAttribute('aria-pressed', 'true');
        expect(screen.getByTestId('price-solo')).toHaveTextContent('$54.00');
        expect(screen.getByTestId('price-duo')).toHaveTextContent('$89.00');
        expect(screen.getByText('$4.50 a month, billed yearly')).toBeInTheDocument();
        // No yearly Group price was decided: it stays monthly.
        expect(screen.getByTestId('price-group')).toHaveTextContent('$19.99');
        expect(within(await card('Group')).getByText('Billed monthly')).toBeInTheDocument();
    });

    it('sends signed-out visitors to sign up, with the Duo trial as the main offer', async () => {
        open();
        const duo = await card(/^Duo/);
        expect(within(duo).getByRole('link', {name: 'Try Duo free for 7 days'})).toHaveAttribute('href', '/Register');
        expect(within(await card('Free')).getByRole('link', {name: 'Start free'})).toHaveAttribute('href', '/Register');
    });

    it('compares the plans with the limits from the server', async () => {
        open();
        const table = await screen.findByRole('table');
        const chat = within(table).getByRole('row', {name: /AI chat: talks it through/});
        expect(chat).toHaveTextContent('3 messages a week');
        expect(chat).toHaveTextContent('333 messages a month');
        expect(chat).toHaveTextContent('600 messages a month, shared by you two');
        const voting = within(table).getByRole('row', {name: /Voting night/});
        expect(within(voting).getAllByText('Not included')).toHaveLength(3);
        expect(within(voting).getAllByText('Included')).toHaveLength(1);
    });

    it('shows each plan opening only its own space', async () => {
        open();
        const table = await screen.findByRole('table');
        const row = (name) => within(within(table).getByRole('row', {name})).getAllByRole('cell').map((c) => c.textContent);
        expect(row(/^Your Wrapped/)).toEqual(['Short version', 'Full', 'Full', 'Short version']);
        expect(row(/^Couple Wrapped/)).toEqual(['Short version', 'Short version', 'Full', 'Short version']);
        expect(row(/^Group Wrapped/)).toEqual(['Short version', 'Short version', 'Short version', 'Full']);
        expect(row(/^Live swipe together/)).toEqual(['2 a week, 30 cards each', '2 a week, 30 cards each',
            'Unlimited, with filters', '2 a week, 30 cards each']);
        expect(row(/^Surprise Me, just for you/)).toEqual(['3 a day', 'Unlimited', 'Unlimited', '3 a day']);
        expect(within(await card('Free')).getByText('Surprise Me: 3 a day')).toBeInTheDocument();
    });

    it('prices a group by its size, 6 to 10 people', async () => {
        open();
        const more = await screen.findByRole('button', {name: 'One person more'});
        expect(screen.getByRole('button', {name: 'One person fewer'})).toBeDisabled();
        expect(screen.getByTestId('group-total')).toHaveTextContent('$19.99 a month');
        fireEvent.click(more);
        expect(screen.getByTestId('group-total')).toHaveTextContent('$24.98 a month');
        fireEvent.change(screen.getByLabelText('People in the group'), {target: {value: '10'}});
        expect(screen.getByTestId('group-total')).toHaveTextContent('$39.95 a month');
        expect(more).toBeDisabled();
    });

    it('shows an error with retry when the plans cannot load', async () => {
        subs.getPlans.mockRejectedValueOnce(new Error('down'));
        open();
        expect(await screen.findByRole('alert')).toHaveTextContent("We couldn't load the plans.");
        fireEvent.click(screen.getByRole('button', {name: 'Try again'}));
        expect(await screen.findByTestId('price-solo')).toBeInTheDocument();
    });

    it('asks which plan people want instead of taking money while payments are closed', async () => {
        auth.user = {id: 1, subscriptionPlan: 'FREE', entitlements: {trialAvailable: true}};
        const asked = vi.fn();
        const stop = onPlanPrompt(asked);
        open('/Pricing?from=FAVORITES');
        fireEvent.click(within(await card('Solo')).getByRole('button', {name: 'I want Solo for $5.99 a month'}));
        expect(asked).toHaveBeenLastCalledWith({plan: 'SOLO', period: 'MONTH', source: 'FAVORITES'});
        fireEvent.click(screen.getByRole('button', {name: /yearly/i}));
        fireEvent.click(within(await card(/^Duo/)).getByRole('button', {name: 'I want Duo for $89.00 a year'}));
        expect(asked).toHaveBeenLastCalledWith({plan: 'DUO', period: 'YEAR', source: 'FAVORITES'});
        // Group has no yearly price.
        fireEvent.click(within(await card('Group')).getByRole('button', {name: 'I want Group for $19.99 a month'}));
        expect(asked).toHaveBeenLastCalledWith({plan: 'GROUP', period: 'MONTH', source: 'FAVORITES'});
        stop();
        expect(subs.createCheckoutSession).not.toHaveBeenCalled();
        expect(interest.view).toHaveBeenCalledExactlyOnceWith('FAVORITES');
    });

    it('counts only signed-in visits and ignores an unknown source', async () => {
        open('/Pricing?from=nonsense');
        await screen.findByTestId('price-solo');
        expect(interest.view).not.toHaveBeenCalled();
        auth.user = {id: 1, subscriptionPlan: 'FREE', entitlements: {}};
        open('/Pricing?from=nonsense');
        expect(interest.view).toHaveBeenCalledExactlyOnceWith(null);
    });

    it('answers "Payments are coming soon" while Stripe is mocked (503)', async () => {
        auth.user = {id: 1, subscriptionPlan: 'FREE', entitlements: {trialAvailable: true}};
        subs.getPlans.mockResolvedValue({...PLANS, paymentsOpen: true});
        subs.createCheckoutSession.mockRejectedValueOnce({response: {status: 503, data: {message: 'Service Unavailable'}}});
        open();
        fireEvent.click(within(await card('Solo')).getByRole('button', {name: 'Choose Solo'}));
        expect(await screen.findByText('Payments are coming soon. You can keep using the free plan until then.')).toHaveAttribute('role', 'status');
        expect(screen.queryByText('Service Unavailable')).not.toBeInTheDocument();
        expect(within(await card('Free')).getByRole('button', {name: 'Your plan'})).toBeDisabled();
    });

    it('still shows other checkout errors', async () => {
        auth.user = {id: 1, subscriptionPlan: 'FREE', entitlements: {trialAvailable: false}};
        subs.getPlans.mockResolvedValue({...PLANS, paymentsOpen: true});
        subs.createCheckoutSession.mockRejectedValueOnce({response: {status: 409, data: {message: 'Already subscribed'}}});
        open();
        const duo = await card(/^Duo/);
        expect(within(duo).queryByRole('button', {name: /Try Duo/})).not.toBeInTheDocument();
        fireEvent.click(within(duo).getByRole('button', {name: 'Choose Duo'}));
        expect(await screen.findByText('Already subscribed')).toBeInTheDocument();
    });

    it('starts the in-app Duo trial and refreshes the plan', async () => {
        auth.user = {id: 1, subscriptionPlan: 'FREE', entitlements: {trialAvailable: true}};
        subs.startTrial.mockResolvedValueOnce({trialEndsAt: '2026-12-27T10:00:00'});
        open();
        fireEvent.click(within(await card(/^Duo/)).getByRole('button', {name: 'Try Duo free for 7 days'}));
        expect(await screen.findByText(/Your Duo trial is on until/)).toHaveAttribute('role', 'status');
        expect(subs.startTrial).toHaveBeenCalledOnce();
        expect(auth.refreshUser).toHaveBeenCalledOnce();
    });

    it('explains a used trial (409)', async () => {
        auth.user = {id: 1, subscriptionPlan: 'FREE', entitlements: {trialAvailable: true}};
        subs.startTrial.mockRejectedValueOnce({response: {status: 409}});
        open();
        fireEvent.click(within(await card(/^Duo/)).getByRole('button', {name: 'Try Duo free for 7 days'}));
        expect(await screen.findByRole('alert')).toHaveTextContent('already been used');
    });

    it('marks the plans the user already has', async () => {
        auth.user = {id: 1, subscriptionPlan: 'SOLO', entitlements: {groupPlanSlots: 8, trialAvailable: false}};
        open();
        expect(within(await card('Solo')).getByRole('button', {name: 'Manage subscription'})).toBeEnabled();
        expect(within(await card('Group')).getByRole('button', {name: 'Manage subscription'})).toBeEnabled();
        expect(within(await card('Free')).getByRole('button', {name: 'Included for free'})).toBeDisabled();
    });
});
