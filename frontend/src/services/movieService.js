import api from '../api/axios';

export const movieService = {
    search: async (title) => {
        const response = await api.get(`/movies/search`, {params: {title}});
        return response.data;
    },
    searchAll: async (title) => {
        const response = await api.get(`/movies/search-all`, {params: {title}});
        return response.data;
    },
    advancedSearch: async (query, page = 0, size = 20) => {
        const response = await api.get(`/movies/advanced-search`, {params: {query, page, size}});
        return response.data;
    },
    // F-10: type is "movie", "series" or undefined (both).
    aiSearch: async (query, page = 0, size = 20, type = undefined) => {
        const response = await api.get(`/movies/search/ai`, {params: {query, page, size, type}});
        return response.data;
    },
    searchByGenres: async (genres, page = 0, size = 20) => {
        const response = await api.get(`/movies/by-genres`, {params: {genres: genres.join(','), page, size}});
        return response.data;
    },
    getByEmotion: async (emotion) => {
        const response = await api.get(`/movies/by-emotion`, {params: {emotion}});
        return response.data;
    },
    getByEmotions: async (emotions) => {
        const response = await api.get(`/movies/by-emotions`, {params: {emotions: emotions.join(',')}});
        return response.data;
    },
    filter: async (genres, emotions, page = 0, size = 20, awarded = false, type = undefined) => {
        const params = {};
        if (type) params.type = type;
        if (genres && genres.length > 0) params.genres = genres.join(',');
        if (emotions && emotions.length > 0) params.emotions = emotions.join(',');
        params.page = page;
        params.size = size;
        params.awarded = awarded;
        const response = await api.get(`/movies/filter`, {params});
        return response.data;
    },
    autocomplete: async (query, limit = 5) => {
        const response = await api.get(`/movies/autocomplete`, {params: {query, limit}});
        return response.data;
    },
    getDetails: async (id) => {
        const response = await api.get(`/movies/${id}`);
        return response.data;
    },
    /** A poster to use when the film's own is missing or does not load; null when there is none. */
    getPoster: async (id) => {
        const response = await api.get(`/movies/${id}/poster`);
        return response.data?.poster || null;
    },
    batchRatings: async (ids) => {
        const response = await api.post('/movies/batch-ratings', {ids});
        return response.data;
    },
    getRecommendations: async () => {
        const response = await api.get(`/movies/recommendations`);
        return response.data;
    }
};
