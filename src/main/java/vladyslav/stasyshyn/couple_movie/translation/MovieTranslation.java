package vladyslav.stasyshyn.couple_movie.translation;

/**
 * F-13: one film's data in one language. Any field may be null (TMDB often has a plot but keeps the original title);
 * a null field falls back to the English catalogue value.
 */
public record MovieTranslation(String imdbId, String language, String title, String overview, String tagline,
                               Source source) {

    public enum Source { TMDB, AI, MANUAL }
}
