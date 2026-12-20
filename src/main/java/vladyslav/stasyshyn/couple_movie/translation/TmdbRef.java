package vladyslav.stasyshyn.couple_movie.translation;

/** A TMDB entry: its id and whether it is a {@code movie} or a {@code tv} series (the catalogue has both). */
public record TmdbRef(int id, String type) {
}
