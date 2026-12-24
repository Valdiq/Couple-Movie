import api from '../api/axios';

// F-08: a person's own Wrapped, Couple Wrapped and Group Wrapped. Only the person, the couple or the group's members
// can open one (404 otherwise).
// period: {year: 2025} or, for admins and test setups only, {from: '2026-03-01', to: '2026-03-31'}.
function query(period = {}) {
    const params = {};
    for (const key of ['year', 'from', 'to']) {
        if (period[key] != null && period[key] !== '') params[key] = period[key];
    }
    return {params};
}

export const wrappedService = {
    mine: async (period) => (await api.get('/wrapped/me', query(period))).data,
    couple: async (period) => (await api.get('/wrapped/couple', query(period))).data,
    group: async (groupId, period) => (await api.get(`/wrapped/groups/${groupId}`, query(period))).data,
};
