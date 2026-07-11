import api from '../api/axios';

export const subscriptionService = {
    createCheckoutSession: async () => {
        const response = await api.post('/subscription/checkout');
        return response.data;
    },

    createPortalSession: async () => {
        const response = await api.post('/subscription/portal');
        return response.data;
    }
};
