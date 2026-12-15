import React from 'react';
import {describe, expect, it, vi} from 'vitest';
import {fireEvent, render, screen} from '@testing-library/react';

const createCheckoutSession = vi.hoisted(() => vi.fn());
vi.mock('@/services/subscriptionService', () => ({subscriptionService: {createCheckoutSession}}));
vi.mock('@/lib/AuthContext', () => ({useAuth: () => ({user: {id: 1, subscriptionPlan: 'FREE'}})}));

import Pricing from './Pricing';

const clickUpgrade = () => {
    const buttons = screen.getAllByRole('button').filter(b => !b.disabled);
    fireEvent.click(buttons[buttons.length - 1]);
};

describe('Pricing checkout', () => {
    it('shows "Payments are coming soon" when checkout answers 503', async () => {
        createCheckoutSession.mockRejectedValueOnce({response: {status: 503, data: {message: 'Service Unavailable'}}});
        render(<Pricing/>);
        clickUpgrade();
        expect(await screen.findByRole('status')).toHaveTextContent(/payments are coming soon/i);
        expect(screen.queryByText('Service Unavailable')).not.toBeInTheDocument();
    });

    it('still shows other errors', async () => {
        createCheckoutSession.mockRejectedValueOnce({response: {status: 409, data: {message: 'Already subscribed'}}});
        render(<Pricing/>);
        clickUpgrade();
        expect(await screen.findByText('Already subscribed')).toBeInTheDocument();
    });
});
