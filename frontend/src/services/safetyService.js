import api from '../api/axios';
import {BACKEND_ORIGIN} from '../api/config';

// "Users and safety" (admins only).
const admin = {baseURL: `${BACKEND_ORIGIN}/api/admin`};

export const safetyService = {
    users: async (query, page) => (await api.get('/safety/users', {...admin, params: {query, page}})).data,
    /** days: a number, or null for "until I undo it" */
    pause: async (id, days) => api.post(`/safety/users/${id}/pause`, {days}, admin),
    ban: async (id) => api.post(`/safety/users/${id}/ban`, {}, admin),
    restore: async (id) => api.post(`/safety/users/${id}/restore`, {}, admin),
    aiChat: async () => (await api.get('/safety/ai-chat', admin)).data.on,
    setAiChat: async (on) => (await api.put('/safety/ai-chat', {on}, admin)).data.on,
};
