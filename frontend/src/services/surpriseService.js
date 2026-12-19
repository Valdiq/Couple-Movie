import api from '../api/axios';

// F-14: Surprise Me. POST because a roll may count against the free daily allowance.
export const surpriseService = {
    /** target: 'ME' | 'COUPLE' | {groupId}; choices: {mood, maxRuntime, era}; exclude: ids shown earlier this round. */
    pick: async (target, choices = {}, exclude = []) => {
        const body = {
            mood: choices.mood || undefined,
            maxRuntime: choices.maxRuntime ? Number(choices.maxRuntime) : undefined,
            era: choices.era && choices.era !== 'ANY' ? choices.era : undefined,
            exclude: exclude.length ? exclude : undefined,
        };
        if (target && typeof target === 'object') {
            return (await api.post(`/surprise/groups/${target.groupId}`, body)).data;
        }
        return (await api.post('/surprise', {...body, who: target || 'ME'})).data;
    },
};
