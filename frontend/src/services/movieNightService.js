import api from '../api/axios';

// F-12: movie-night planner. A couple's nights only for the two partners, a group's for its members.
// plan: {localStart: '2026-12-24T20:00', timeZone: 'Europe/Warsaw', imdbId: null | 'tt..', repeatWeekly: false}
export const movieNightService = {
    couple: async () => (await api.get('/movie-nights/couple')).data,
    group: async (groupId) => (await api.get(`/movie-nights/groups/${groupId}`)).data,
    get: async (id) => (await api.get(`/movie-nights/${id}`)).data,
    planCouple: async (plan) => (await api.post('/movie-nights/couple', plan)).data,
    planGroup: async (groupId, plan) => (await api.post(`/movie-nights/groups/${groupId}`, plan)).data,
    update: async (id, plan) => (await api.put(`/movie-nights/${id}`, plan)).data,
    /** answer: 'YES' | 'MAYBE' | 'NO' */
    rsvp: async (id, answer) => (await api.post(`/movie-nights/${id}/rsvp`, {answer})).data,
    linkVote: async (id, voteId) => (await api.post(`/movie-nights/${id}/vote`, {voteId})).data,
    watched: async (id) => (await api.post(`/movie-nights/${id}/watched`)).data,
    skip: async (id) => (await api.post(`/movie-nights/${id}/skip`)).data,
    cancel: async (id) => (await api.post(`/movie-nights/${id}/cancel`)).data,
};
