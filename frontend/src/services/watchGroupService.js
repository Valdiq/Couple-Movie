import api from '../api/axios';

export const watchGroupService = {
    create: async (name) => {
        const response = await api.post('/group-watch', { name });
        return response.data;
    },
    join: async (groupKey) => {
        const response = await api.post(`/group-watch/join/${groupKey}`);
        return response.data;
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
    rateOrStatusMovie: async (groupKey, imdbId, payload) => {
        const response = await api.put(`/group-watch/${groupKey}/movies/${imdbId}`, payload);
        return response.data;
    }
};
