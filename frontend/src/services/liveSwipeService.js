import api, {translateProblem} from '../api/axios';
import {API_BASE_URL} from '../api/config';
import {createSseParser} from '../lib/sse';
import {currentLanguage} from '../i18n';

// F-02: live swipe sessions. The event stream is read with fetch (EventSource cannot send the token) and
// reconnects on its own; every "state" event carries the full shared state with a version, so a repeated or
// late event is harmless (the page keeps the newest version).
const base = '/live-swipe/sessions';

export const liveSwipeService = {
    // F-14: seedImdbId puts a Surprise Me pick on the first card.
    start: async ({kind, groupKey, filters, seedImdbId}) => (await api.post(base, {kind, groupKey, filters, seedImdbId})).data,
    open: async () => (await api.get(`${base}/open`)).data,
    get: async (id) => (await api.get(`${base}/${id}`)).data,
    join: async (id) => (await api.post(`${base}/${id}/join`)).data,
    swipe: async (id, imdbId, liked) => (await api.post(`${base}/${id}/swipes`, {imdbId, liked})).data,
    end: async (id) => api.post(`${base}/${id}/end`),
    addToList: async (id, imdbId) => (await api.post(`${base}/${id}/matches/${encodeURIComponent(imdbId)}/list`)).data,

    /**
     * Streams the session's shared state until `signal` aborts. Calls onState(state) per event and
     * onConnection(true|false) when the stream opens or drops. Stops for good on 401/403/404.
     */
    stream({id, onState, onConnection, signal}) {
        return streamEvents({
            url: `${API_BASE_URL}${base}/${id}/events`,
            headers: () => {
                const token = localStorage.getItem('jwt');
                return token ? {Authorization: `Bearer ${token}`} : {};
            },
            onState, onConnection, signal,
        });
    },
};

/**
 * Reads a session's event stream (F-02; F-01 guests use it with their guest token) until `signal` aborts.
 * `headers()` is called per connection, so a refreshed credential is picked up on reconnect.
 */
export async function streamEvents({url, headers, onState, onConnection, signal}) {
    let delay = 1000;
    while (!signal.aborted) {
        try {
            const response = await fetch(url, {
                headers: {
                    Accept: 'text/event-stream, application/json',
                    'Accept-Language': currentLanguage(),
                    ...headers(),
                },
                signal,
            });
            if ([401, 403, 404].includes(response.status)) {
                let problem = {};
                try {
                    problem = await response.json();
                } catch {
                    // No problem body.
                }
                const error = new Error(translateProblem(problem) || 'Not available');
                error.status = response.status;
                throw error;
            }
            if (!response.ok || !response.body) throw new Error(`stream ${response.status}`);
            onConnection?.(true);
            delay = 1000;
            const reader = response.body.getReader();
            const decoder = new TextDecoder();
            const parser = createSseParser(({event, data}) => {
                if (event === 'state' && data && typeof data === 'object') onState(data);
            });
            for (;;) {
                const {done, value} = await reader.read();
                if (done) break;
                parser.push(decoder.decode(value, {stream: true}));
            }
        } catch (error) {
            if (signal.aborted) return;
            if (error.status) throw error;
        }
        onConnection?.(false);
        await new Promise((resolve) => setTimeout(resolve, delay));
        delay = Math.min(delay * 2, 15000);
    }
}
