import api from '../api/axios';

// F-07: sealed post-film ratings. scope is {kind: 'couple'} or {kind: 'group', groupId}.
const base = (scope) => (scope.kind === 'group' ? `/sealed-ratings/groups/${scope.groupId}` : '/sealed-ratings/couple');

export const sealedRatingService = {
    list: async (scope) => (await api.get(base(scope))).data,
    seal: async (scope, imdbId, rating, note) =>
        (await api.post(`${base(scope)}/${encodeURIComponent(imdbId)}`, {rating, note: note || null})).data,
};
