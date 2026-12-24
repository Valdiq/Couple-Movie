package vladyslav.stasyshyn.couple_movie.history;

import java.time.LocalDate;

/**
 * F-04: one film from an export, before matching.
 *
 * @param imdbId  IMDb id ({@code tt...}) when the export has one (IMDb), else null (Letterboxd)
 * @param title   the title as exported, never blank when {@code imdbId} is null
 * @param year    release year, or null when missing or not a year
 * @param watched seen (ratings, watched, diary) rather than only on the watchlist
 * @param rating  the user's rating on the app's 0.5 to 5 scale, or null
 * @param seenOn  the day it was watched, or else logged or rated, or null
 */
public record HistoryRow(String imdbId, String title, Integer year, boolean watched, Double rating, LocalDate seenOn) {
}
