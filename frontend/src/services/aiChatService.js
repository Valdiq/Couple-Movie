import api, {translateProblem} from '../api/axios';
import {API_BASE_URL} from '../api/config';
import {createSseParser} from '../lib/sse';
import {currentLanguage} from '../i18n';
import {isPlanLimit, openPlanPrompt} from '../lib/planPrompt';

// IMP-16: AI chat v2 ("decide together"). The answer streams as Server-Sent Events over fetch, because axios
// cannot read a response while it arrives. Events: meta, token, card, action, done, error.
export const aiChatService = {
    async stream({message, conversationId, onEvent, signal}) {
        const token = localStorage.getItem('jwt');
        const response = await fetch(`${API_BASE_URL}/ai/chat/stream`, {
            method: 'POST',
            headers: {
                'Content-Type': 'application/json',
                Accept: 'text/event-stream, application/json',
                'Accept-Language': currentLanguage(),
                ...(token ? {Authorization: `Bearer ${token}`} : {}),
            },
            body: JSON.stringify(conversationId ? {message, conversationId} : {message}),
            signal,
        });
        if (!response.ok) {
            let problem = {};
            try {
                problem = await response.json();
            } catch {
                // No problem body.
            }
            const error = new Error(translateProblem(problem) || problem.detail || problem.message || 'Request failed');
            error.status = response.status;
            error.code = problem.code;
            if (isPlanLimit(problem)) openPlanPrompt({limit: problem.limit, plans: problem.plans});
            throw error;
        }
        const reader = response.body.getReader();
        const decoder = new TextDecoder();
        const parser = createSseParser(onEvent);
        for (;;) {
            const {done, value} = await reader.read();
            if (done) break;
            parser.push(decoder.decode(value, {stream: true}));
        }
        parser.flush();
    },
    getConversation: async (id) => (await api.get(`/ai/chat/conversations/${id}`)).data,
    confirmAction: async (id) => (await api.post(`/ai/chat/actions/${id}/confirm`)).data,
    declineAction: async (id) => (await api.post(`/ai/chat/actions/${id}/decline`)).data,
};
