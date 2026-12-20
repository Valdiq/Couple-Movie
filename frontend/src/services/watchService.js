import api from '../api/axios';

// F-03: where to watch (TMDB watch providers, data by JustWatch) and the caller's country and services.
export const watchService = {
    /** {available, country, link, stream, free, rent, buy, onMyServices, attribution}; country: the browser's */
    forFilm: async (imdbId, country) => (await api.get(`/movies/${encodeURIComponent(imdbId)}/watch-providers`,
        {params: country ? {country} : {}})).data,
    /** {available, country (null = automatic), services: [{id, name, logoUrl}]} */
    settings: async () => (await api.get('/watch/settings')).data,
    /** country: a two-letter code or null for automatic; services: [{id, name, logoUrl}] */
    saveSettings: async (country, services) => (await api.put('/watch/settings', {country, services})).data,
    /** {available, country, countries: [codes], providers: [{id, name, logoUrl}]} */
    catalog: async (country) => (await api.get('/watch/providers', {params: country ? {country} : {}})).data,
};
