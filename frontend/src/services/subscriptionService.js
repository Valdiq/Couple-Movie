import api from '../api/axios';

export const subscriptionService = {
    /** P4.4: configured plan limits (public). */
    getPlans: async () => {
        const response = await api.get('/plans');
        return response.data;
    },

    // shortcut: checkout takes no plan while Stripe is mocked (it answers 503); IMP-18 adds plan, period and slots.
    createCheckoutSession: async () => {
        const response = await api.post('/subscription/checkout');
        return response.data;
    },

    createPortalSession: async () => {
        const response = await api.post('/subscription/portal');
        return response.data;
    },

    /** IMP-14: starts the in-app Duo trial (no card, once per account; 409 when used). */
    startTrial: async () => {
        const response = await api.post('/me/trial');
        return response.data;
    }
};
