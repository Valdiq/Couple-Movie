import api from '../api/axios';
import {isServerUnreachable} from '@/lib/publicRoutes';

export const coupleService = {
    invite: async (username) => {
        const response = await api.post(`/couple/invite?username=${encodeURIComponent(username)}`);
        return response.data;
    },
    getInvites: async () => {
        try {
            const response = await api.get('/couple/invites');
            return response.data;
        } catch (e) {
            return [];
        }
    },
    acceptInvite: async (requestId) => {
        const response = await api.post(`/couple/accept/${requestId}`);
        return response.data;
    },
    rejectInvite: async (requestId) => {
        const response = await api.post(`/couple/reject/${requestId}`);
        return response.data;
    },
    getPartner: async () => {
        try {
            const response = await api.get('/couple/partner');
            return response.data;
        } catch (e) {
            // 404 means "no partner"; a server that does not answer is not that.
            if (isServerUnreachable(e)) throw e;
            return null;
        }
    },
    breakCouple: async () => {
        const response = await api.post('/couple/break');
        return response.data;
    }
};
