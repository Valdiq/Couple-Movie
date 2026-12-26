import {movieService} from '../services/movieService';
import {watchGroupService} from '../services/watchGroupService';

const mapOmdbToFrontend = (m) => ({
    id: m.imdbID || m.imdbId || m.imdbid,
    title: m.Title || m.title,
    poster: m.Poster || m.poster,
    year: m.Year || m.year,
    type: m.Type || m.type,
    genre: m.Genre || m.genre,
    director: m.Director || m.director,
    writer: m.Writer || m.writer,
    actors: m.Actors || m.actors,
    plot: m.Plot || m.plot,
    language: m.Language || m.language,
    country: m.Country || m.country,
    awards: m.Awards || m.awards,
    runtime: m.Runtime || m.runtime,
    imdb_rating: m.imdbRating || m.imdb_rating || m.imdbrating,
    imdb_votes: m.imdbVotes || m.imdb_votes || m.imdbvotes,
    // F-13: set when the title, plot or tagline is a translation (English catalogue title, TMDB or AI).
    original_title: m.OriginalTitle || m.originalTitle,
    tagline: m.tagline,
    translation_source: m.translationSource,
    // F-10: series only.
    seasons: m.seasons,
    episodes: m.episodes,
    series_status: m.seriesStatus,
    networks: m.networks,
});

const pageOf = (response) => ({
    movies: (response.movies || []).map(mapOmdbToFrontend),
    totalHits: response.totalHits || 0,
    page: response.page,
    size: response.size,
});

export const Movie = {
    list: async (sort, limit) => {
        return [];
    },
    // These three pass a failure on, so the page can say that it failed instead of "nothing found".
    search: async (title) => {
        const response = await movieService.searchAll(title);
        const searchResults = response?.Search || response?.search || [];
        return Array.isArray(searchResults) ? searchResults.map(mapOmdbToFrontend) : [];
    },
    aiSearch: async (query, page = 0, size = 20, type = undefined) => {
        const response = await movieService.aiSearch(query, page, size, type);
        return pageOf(response);
    },
    autocomplete: async (query, limit = 5) => {
        try {
            const results = await movieService.autocomplete(query, limit);
            if (Array.isArray(results)) {
                return results.map(mapOmdbToFrontend);
            }
            return [];
        } catch (e) {
            console.error("Failed to autocomplete movies", e);
            return [];
        }
    },
    batchRatings: async (ids) => {
        try {
            return await movieService.batchRatings(ids);
        } catch (e) {
            return {};
        }
    },
    getDetails: async (imdbId) => {
        try {
            const data = await movieService.getDetails(imdbId);
            const mapped = mapOmdbToFrontend(data);
            if (data.ai_emotions || data.aiEmotions) {
                mapped.ai_emotions = data.ai_emotions || data.aiEmotions || [];
            }
            return mapped;
        } catch (e) {
            console.error("Failed to get movie details", e);
            return null;
        }
    },
    filter: async (genres, emotions, page = 0, size = 20, awarded = false, type = undefined) => {
        const response = await movieService.filter(genres, emotions, page, size, awarded, type);
        return pageOf(response);
    },
    get: async (id) => {
        return movieService.getDetails(id);
    },
    /** F-14: the film of a Surprise Me response in the shape the details dialog uses. */
    fromApi: (m) => (m ? mapOmdbToFrontend(m) : null),
    getRecommendations: async () => {
        try {
            const response = await movieService.getRecommendations();
            if (!response) return {groups: [], message: null};
            return {
                groups: (response.groups || []).map(g => ({
                    reason: g.reason,
                    seedTitle: g.seedTitle,
                    movies: (g.movies || []).map(mapOmdbToFrontend)
                })),
                message: response.message,
                messageCode: response.messageCode
            };
        } catch (e) {
            console.error("Failed to fetch recommendations", e);
            return {groups: [], message: null};
        }
    },
    getGroupRecommendations: async (groupKey) => {
        try {
            const response = await watchGroupService.getRecommendations(groupKey);
            if (!response) return {groups: [], message: null};
            return {
                groups: (response.groups || []).map(g => ({
                    reason: g.reason,
                    seedTitle: g.seedTitle,
                    movies: (g.movies || []).map(mapOmdbToFrontend)
                })),
                message: response.message,
                messageCode: response.messageCode
            };
        } catch (e) {
            console.error("Failed to fetch group recommendations", e);
            return {groups: [], message: null};
        }
    }
};
