import axios from 'axios';
import api, {translateProblem} from '../api/axios';
import {API_BASE_URL} from '../api/config';
import {currentLanguage} from '../i18n';
import {streamEvents} from './liveSwipeService';

// F-01: guest invite links. The inviter uses the normal (signed-in) client. A guest uses a separate client that
// sends only the guest token (X-Guest-Token), so a guest's 401 never signs anyone out and an account token is never
// mixed with a guest pass. The guest pass is kept in localStorage until the guest signs up (then it is claimed) or
// it expires; it holds no personal data beyond what the server already has.

const PENDING_KEY = 'cm_guest_invite';

const guestApi = axios.create({baseURL: API_BASE_URL, headers: {'Content-Type': 'application/json'}});
guestApi.interceptors.request.use((config) => {
    config.headers['Accept-Language'] = currentLanguage();
    return config;
});
guestApi.interceptors.response.use((r) => r, (error) => {
    const data = error.response?.data;
    if (data && typeof data === 'object' && data.code) {
        const translated = translateProblem(data);
        if (translated) data.message = translated;
    }
    return Promise.reject(error);
});

const guestHeaders = (guestToken) => ({'X-Guest-Token': guestToken});

/** The link to share: the token sits in the fragment, so it never reaches a server log or a Referer header. */
export const inviteLink = (token) => `${window.location.origin}/invite#${token}`;

export const inviteService = {
    create: async (sessionId) => (await api.post('/invites', sessionId ? {sessionId} : {})).data,
    active: async () => (await api.get('/invites')).data,
    revoke: async (id) => api.delete(`/invites/${id}`),
    preview: async (token) => (await guestApi.post('/invites/preview', {token})).data,
    joinAsGuest: async (token, displayName) => (await guestApi.post('/invites/guest', {token, displayName})).data,
    accept: async (token, guestToken) => (await api.post('/invites/accept', {token},
        guestToken ? {headers: guestHeaders(guestToken)} : undefined)).data,

    /** A live swipe client for the Session view, acting as the guest. */
    guestClient(guestToken) {
        const headers = () => guestHeaders(guestToken);
        return {
            guest: true,
            load: async () => (await guestApi.get('/guest/session', {headers: headers()})).data,
            swipe: async (_id, imdbId, liked) => (await guestApi.post('/guest/session/swipes', {imdbId, liked},
                {headers: headers()})).data,
            stream: ({onState, onConnection, signal}) => streamEvents({
                url: `${API_BASE_URL}/guest/session/events`, headers, onState, onConnection, signal,
            }),
        };
    },
};

/** The guest pass of this browser, or null when there is none or it has expired. */
export function pendingGuest() {
    try {
        const saved = JSON.parse(localStorage.getItem(PENDING_KEY) || 'null');
        if (!saved?.guestToken || !saved?.inviteToken) return null;
        if (saved.expiresAt && Date.parse(`${saved.expiresAt}Z`) < Date.now()) {
            localStorage.removeItem(PENDING_KEY);
            return null;
        }
        return saved;
    } catch {
        return null;
    }
}

export const savePendingGuest = (pass) => localStorage.setItem(PENDING_KEY, JSON.stringify(pass));
export const clearPendingGuest = () => localStorage.removeItem(PENDING_KEY);
