// Seeds the one film the suite uses. "Surprise Me" picks a random row of the movies table, and the
// e2e database holds only this film, so both partners get the same one. Details are complete, so the
// backend never calls OMDb.
import {sql, SEED_MOVIE} from './helpers.js';

export default async function globalSetup() {
    sql(`INSERT INTO movies (imdb_id, title, year_val, type, genre, director, writer, plot, runtime, imdb_rating, imdb_votes, poster)
         VALUES ('${SEED_MOVIE.id}', '${SEED_MOVIE.title}', '2024', 'movie', 'Drama, Romance', 'E2e Director',
                 'E2e Writer', 'Two people share one evening and one film.', '101 min', 7.4, '12,345', '')
         ON CONFLICT (imdb_id) DO NOTHING;`);
    const others = sql(`SELECT count(*) FROM movies WHERE imdb_id <> '${SEED_MOVIE.id}';`);
    if (others !== '0') {
        throw new Error(`The e2e database must hold only the seed film (found ${others} others). Use e2e/start-backend.sh.`);
    }
}
