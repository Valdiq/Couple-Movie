import api from '../api/axios';

// F-11: group voting night (ranked choice). Only members of the group get anything back.
export const groupVoteService = {
    forGroup: async (groupId) => (await api.get(`/group-votes/groups/${groupId}`)).data,
    get: async (voteId) => (await api.get(`/group-votes/${voteId}`)).data,
    /** candidates: [{imdbId, source: 'LIST' | 'MATCH' | 'SURPRISE' | 'SEARCH'}] */
    start: async (groupId, candidates, deadlineMinutes) =>
        (await api.post(`/group-votes/groups/${groupId}`, {candidates, deadlineMinutes})).data,
    /** ranking: imdbIds, first choice first */
    ballot: async (voteId, ranking) => (await api.post(`/group-votes/${voteId}/ballot`, {ranking})).data,
    cancel: async (voteId) => (await api.post(`/group-votes/${voteId}/cancel`)).data,
};
