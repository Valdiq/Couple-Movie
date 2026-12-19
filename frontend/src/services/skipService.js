import api from '../api/axios';

// F-09: the caller's own skip history. "Not for me" (and undo) on recommendation cards, and the Profile panel.
export const skipService = {
    notForMe: async (imdbId) => api.post(`/skips/not-for-me/${encodeURIComponent(imdbId)}`),
    undoNotForMe: async (imdbId) => api.delete(`/skips/not-for-me/${encodeURIComponent(imdbId)}`),
    /** {total, bySource: {LIVE_SWIPE, SURPRISE, NOT_FOR_ME, IMPORT}, hideDays} */
    summary: async () => (await api.get('/skips')).data,
    setHideDays: async (hideDays) => (await api.put('/skips/settings', {hideDays})).data,
    reset: async () => (await api.delete('/skips')).data,
};
