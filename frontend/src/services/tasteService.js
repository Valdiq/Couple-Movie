import api from '../api/axios';

// F-06: compatibility score (free) and taste insights (Duo for a couple, the host's Group plan for a group).
export const tasteService = {
    /** The person's own taste: `profile` with Solo or Duo, else `preview`. */
    me: async () => (await api.get('/taste/me')).data,
    couple: async () => (await api.get('/taste/couple')).data,
    group: async (groupId) => (await api.get(`/taste/groups/${groupId}`)).data,
};
