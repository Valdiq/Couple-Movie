package vladyslav.stasyshyn.couple_movie.taste;

import java.util.List;

/**
 * One person's own taste, read from the films they saved (Favorites page). The full profile comes with Solo or Duo;
 * without it only the {@code preview} is filled: one true fact and how much more there is.
 *
 * @param status READY, or COLD_START below {@code minFilms} saved films
 */
public record TasteProfile(String status, int films, int minFilms, boolean unlocked, String unlockPlan, Full profile,
                           Preview preview) {

    /** A genre or decade with its share of the person's taste in percent. */
    public record Share(String key, int percent) {
    }

    /** An actor or director in {@code films} of the films they like (two or more). */
    public record Name(String name, int films) {
    }

    /** A genre's share in the first and in the second half of the saved films, in the order they were saved. */
    public record Change(String genre, int before, int now) {
    }

    public record Full(List<Share> genres, List<Share> decades, List<Name> directors, List<Name> actors,
                       List<Change> changes) {
    }

    public record Preview(String topDecade, int directors, int actors, int changes) {
    }
}
