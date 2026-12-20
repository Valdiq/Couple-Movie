package vladyslav.stasyshyn.couple_movie.series;

import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;

import java.util.Locale;

/**
 * F-10: which kind of title a search or a live swipe deck shows. Films and series share the catalogue; a missing
 * type counts as a film, as it always has.
 */
public enum ContentType {
    ALL, MOVIE, SERIES;

    /** The normalised catalogue type in SQL, for alias {@code m}; matches {@code movies_content_type_idx}. */
    public static final String SQL_TYPE = "coalesce(lower(m.type), 'movie')";

    /**
     * Parses a request value (any case: {@code all}, {@code movie}, {@code series}); blank gives {@code fallback}.
     *
     * @throws BadRequestException for anything else
     */
    public static ContentType parse(String value, ContentType fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return valueOf(value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("type must be all, movie or series");
        }
    }

    /** True when a catalogue type ({@code movie}, {@code series}, null ...) is of this kind. */
    public boolean matches(String type) {
        return switch (this) {
            case ALL -> true;
            case MOVIE -> type == null || "movie".equalsIgnoreCase(type);
            case SERIES -> "series".equalsIgnoreCase(type);
        };
    }

    /** An SQL condition on alias {@code m} (constant text, no user input), or null for {@link #ALL}. */
    public String sqlCondition() {
        return switch (this) {
            case ALL -> null;
            case MOVIE -> SQL_TYPE + " = 'movie'";
            case SERIES -> SQL_TYPE + " = 'series'";
        };
    }

    public static boolean isSeries(String type) {
        return SERIES.matches(type);
    }
}
