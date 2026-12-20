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

export const Movie = {
    list: async (sort, limit) => {
        return [];
    },
    search: async (title) => {
        try {
            const response = await movieService.searchAll(title);
            const searchResults = response?.Search || response?.search || [];
            if (Array.isArray(searchResults)) {
                return searchResults.map(mapOmdbToFrontend);
            }
            return [];
        } catch (e) {
            console.error("Failed to search movies", e);
            return [];
        }
    },
    advancedSearch: async (query, page = 0, size = 20) => {
        try {
            const response = await movieService.advancedSearch(query, page, size);
            const movies = (response.movies || []).map(mapOmdbToFrontend);
            return {movies, totalHits: response.totalHits || 0, page: response.page, size: response.size};
        } catch (e) {
            console.error("Failed to advanced search movies", e);
            return {movies: [], totalHits: 0, page, size};
        }
    },
    aiSearch: async (query, page = 0, size = 20, type = undefined) => {
        try {
            const response = await movieService.aiSearch(query, page, size, type);
            const movies = (response.movies || []).map(mapOmdbToFrontend);
            return {movies, totalHits: response.totalHits || 0, page: response.page, size: response.size};
        } catch (e) {
            console.error("Failed to AI search movies", e);
            return {movies: [], totalHits: 0, page, size};
        }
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
    searchByGenres: async (genres, page = 0, size = 20) => {
        try {
            const response = await movieService.searchByGenres(genres, page, size);
            const movies = (response.movies || []).map(mapOmdbToFrontend);
            return {movies, totalHits: response.totalHits || 0, page: response.page, size: response.size};
        } catch (e) {
            console.error("Failed to search by genres", e);
            return {movies: [], totalHits: 0, page, size};
        }
    },
    getByEmotion: async (emotion) => {
        try {
            const results = await movieService.getByEmotion(emotion);
            if (Array.isArray(results)) {
                return results.map(mapOmdbToFrontend);
            }
            return [];
        } catch (e) {
            console.error("Failed to get by emotion", e);
            return [];
        }
    },
    getByEmotions: async (emotions) => {
        try {
            const results = await movieService.getByEmotions(emotions);
            if (Array.isArray(results)) {
                return results.map(mapOmdbToFrontend);
            }
            return [];
        } catch (e) {
            console.error("Failed to get by emotions", e);
            return [];
        }
    },
    filter: async (genres, emotions, page = 0, size = 20, awarded = false, type = undefined) => {
        try {
            const response = await movieService.filter(genres, emotions, page, size, awarded, type);
            const movies = (response.movies || []).map(mapOmdbToFrontend);
            return {movies, totalHits: response.totalHits || 0, page: response.page, size: response.size};
        } catch (e) {
            console.error("Failed to filter movies", e);
            return {movies: [], totalHits: 0, page, size};
        }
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
