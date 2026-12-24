package vladyslav.stasyshyn.couple_movie.history;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.time.LocalDate;
import java.util.List;

/**
 * F-04: one film of an import after matching. Exactly one of three states: matched ({@code imdbId} set), ambiguous
 * ({@code options} not empty, the user picks one or skips it) or not found.
 *
 * @param id        position in the import, the key for the user's pick
 * @param title     title as exported
 * @param year      year as exported, or null
 * @param watched   seen, rather than only on the watchlist
 * @param rating    rating on the app's 0.5 to 5 scale, or null
 * @param suggested the option pre-selected for an ambiguous film, or null
 * @param seenOn    the day it was watched, as far as the export says, or null
 */
public record HistoryEntry(int id, String title, Integer year, boolean watched, Double rating, String imdbId,
                           String matchedTitle, String matchedYear, String poster, List<Option> options,
                           String suggested, LocalDate seenOn) {

    public record Option(String imdbId, String title, String year, String poster) {
    }

    @JsonIgnore
    public boolean isMatched() {
        return imdbId != null;
    }

    @JsonIgnore
    public boolean isAmbiguous() {
        return imdbId == null && options != null && !options.isEmpty();
    }
}
