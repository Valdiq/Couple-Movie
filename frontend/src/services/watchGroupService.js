import api from '../api/axios';

export const watchGroupService = {
    create: async (name) => {
        const response = await api.post('/group-watch', { name });
        return response.data;
    },
    join: async (groupKey) => {
        const response = await api.post(`/group-watch/join/${groupKey}`);
        return response.data; // Now returns { message: "..." }
    },
    getMyGroups: async () => {
        const response = await api.get('/group-watch/my-groups');
        return response.data || [];
    },
    getGroup: async (groupKey) => {
        const response = await api.get(`/group-watch/${groupKey}`);
        return response.data;
    },
    addMovie: async (groupKey, imdbId) => {
        const response = await api.post(`/group-watch/${groupKey}/movies`, { imdb_id: imdbId });
        return response.data;
    },
    removeMovie: async (groupKey, imdbId) => {
        const response = await api.delete(`/group-watch/${groupKey}/movies/${imdbId}`);
        return response.data;
    },
    rateOrStatusMovie: async (groupKey, imdbId, payload) => {
        const response = await api.put(`/group-watch/${groupKey}/movies/${imdbId}`, payload);
        return response.data;
    },
    getPendingRequests: async () => {
        const response = await api.get('/group-watch/requests');
        return response.data || [];
    },
    acceptRequest: async (requestId) => {
        const response = await api.post(`/group-watch/requests/${requestId}/accept`);
        return response.data;
    },
    rejectRequest: async (requestId) => {
        const response = await api.post(`/group-watch/requests/${requestId}/reject`);
        return response.data;
    },
    inviteByUsername: async (username) => {
        const response = await api.post('/group-watch/invite-username', { username });
        return response.data;
    },
    removeMember: async (groupKey, userId) => {
        const response = await api.delete(`/group-watch/${groupKey}/members/${userId}`);
        return response.data;
    },
    leaveGroup: async (groupKey) => {
        const response = await api.post(`/group-watch/${groupKey}/leave`);
        return response.data;
    },
    getMyInvitations: async () => {
        const response = await api.get('/group-watch/invitations');
        return response.data || [];
    },
    acceptInvitation: async (requestId) => {
        const response = await api.post(`/group-watch/invitations/${requestId}/accept`);
        return response.data;
    },
    declineInvitation: async (requestId) => {
        const response = await api.post(`/group-watch/invitations/${requestId}/decline`);
        return response.data;
    },
    getRecommendations: async (groupKey) => {
        const response = await api.get(`/group-watch/${groupKey}/recommendations`);
        return response.data;
    }
};
