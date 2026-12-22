import api from '../api/axios';
import {browserCountry} from '@/lib/region';

// F-14: Surprise Me. POST because a roll may count against the free daily allowance.
export const surpriseService = {
    /**
     * target: 'ME' | 'COUPLE' | {groupId}; choices: {mood, maxRuntime, era, myServices (F-03)}; exclude: ids shown earlier this round;
     * skipped: F-09, the film "another one" passes over (counts as the caller's skip).
     */
    pick: async (target, choices = {}, exclude = [], skipped = undefined) => {
        const body = {
            mood: choices.mood || undefined,
            maxRuntime: choices.maxRuntime ? Number(choices.maxRuntime) : undefined,
            era: choices.era && choices.era !== 'ANY' ? choices.era : undefined,
            exclude: exclude.length ? exclude : undefined,
            skipped: skipped || undefined,
            myServices: choices.myServices || undefined,
            country: choices.myServices ? browserCountry() : undefined,
        };
        // R-08: a roll answers in well under a second; give up after 20 s (a sleeping database wakes in a few).
        const config = {timeout: 20000};
        if (target && typeof target === 'object') {
            return (await api.post(`/surprise/groups/${target.groupId}`, body, config)).data;
        }
        return (await api.post('/surprise', {...body, who: target || 'ME'}, config)).data;
    },
};
