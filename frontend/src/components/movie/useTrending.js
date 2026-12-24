import {useQuery} from '@tanstack/react-query';
import api from '@/api/axios';

const mapMovie = (m) => ({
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
    imdbRating: m.imdbRating,
});

/** This week's most watched films, shared by the Trending page and the Search page before a search. */
export function useTrending() {
    return useQuery({
        queryKey: ['trendingMovies'],
        queryFn: async () => (await api.get('/movies/trending')).data.map(mapMovie),
        staleTime: 6 * 60 * 60 * 1000,
    });
}
