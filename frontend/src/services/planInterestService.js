import api from '../api/axios';

// Asking for a paid plan while payments are closed. Nothing here takes money.
export const planInterestService = {
    /** The person saw the prices; `source` is what led them there. Never fails loudly: it is only a count. */
    view: (source) => api.post('/plan-interest/view', {source: source || null}).catch(() => null),
    press: async (plan, period, source) => (await api.post('/plan-interest/press', {plan, period, source: source || null})).data,
    setNotify: async (plan, on) => (await api.put('/plan-interest/notify', {plan, on})).data,
    setAnswer: async (plan, answer) => (await api.put('/plan-interest/answer', {plan, answer})).data,
    unlock: async (plan) => (await api.post('/plan-interest/unlock', {plan})).data,
    /** The owner's statistics page (admins only). */
    statistics: async (withoutMe) => (await api.get('/statistics', {
        baseURL: api.defaults.baseURL.replace(/\/v1\/?$/, '/admin'), params: {withoutMe},
    })).data,
};
