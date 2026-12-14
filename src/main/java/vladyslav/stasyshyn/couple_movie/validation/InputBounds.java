package vladyslav.stasyshyn.couple_movie.validation;

import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.model.WatchStatus;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * Shared input bounds (IMP-05, findings D-07, D-09, T-11, T-13, T-14, D-19) for request bodies that arrive as maps.
 * DTO bodies use the same limits through bean-validation annotations.
 */
public final class InputBounds {

    /** The UI rates with 0.5 to 5 stars in half steps; 0 clears a rating. */
    public static final double MIN_RATING = 0.0;
    public static final double MAX_RATING = 5.0;

    public static final int MAX_PAGE_SIZE = 50;
    public static final int MAX_PAGE = 1000;
    public static final int MAX_BATCH_IDS = 100;
    public static final int MAX_FILTER_VALUES = 20;

    public static final int MAX_EMAIL = 254;
    public static final int MAX_PASSWORD = 128;
    /** BCrypt ignores bytes after 72, so a new password may not be longer. */
    public static final int MAX_NEW_PASSWORD = 72;
    public static final int MAX_NAME = 50;
    public static final int MAX_USERNAME = 30;
    public static final int MAX_TOKEN = 100;
    public static final int MAX_IMDB_ID = 20;
    public static final int MAX_QUERY = 200;
    public static final int MAX_FILTER_VALUE = 50;
    public static final int MAX_GROUP_NAME = 50;
    public static final int MAX_CHAT_MESSAGE = 1000;
    public static final int MAX_FEEDBACK_TOPIC = 100;
    public static final int MAX_FEEDBACK_MESSAGE = 5000;

    private static final String STATUSES =
            Arrays.stream(WatchStatus.values()).map(Enum::name).collect(Collectors.joining(", "));

    private InputBounds() {
    }

    /** A rating as a finite number between {@link #MIN_RATING} and {@link #MAX_RATING}; anything else is a 400. */
    public static double rating(Object raw) {
        double value;
        if (raw instanceof Number number) {
            value = number.doubleValue();
        } else if (raw instanceof String text) {
            try {
                value = Double.parseDouble(text.trim());
            } catch (NumberFormatException e) {
                throw invalidRating();
            }
        } else {
            throw invalidRating();
        }
        if (!Double.isFinite(value) || value < MIN_RATING || value > MAX_RATING) {
            throw invalidRating();
        }
        return value;
    }

    /** One of the {@link WatchStatus} names, exactly; unknown values are a 400 instead of being ignored. */
    public static WatchStatus watchStatus(Object raw) {
        if (raw instanceof String text) {
            for (WatchStatus status : WatchStatus.values()) {
                if (status.name().equals(text)) {
                    return status;
                }
            }
        }
        throw new BadRequestException("watch_status must be one of " + STATUSES);
    }

    /** A boolean sent as JSON true/false (or the strings "true"/"false"). */
    public static boolean bool(Object raw, String field) {
        if (raw instanceof Boolean b) {
            return b;
        }
        if ("true".equals(raw) || "false".equals(raw)) {
            return Boolean.parseBoolean((String) raw);
        }
        throw new BadRequestException(field + " must be true or false");
    }

    /** A required, non-blank text of at most {@code max} characters. */
    public static String requiredText(Object raw, String field, int max) {
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new BadRequestException(field + " is required");
        }
        return maxLength(text, field, max);
    }

    /** {@code text} unchanged if it has at most {@code max} characters (null allowed). */
    public static String maxLength(String text, String field, int max) {
        if (text != null && text.length() > max) {
            throw new BadRequestException(field + " must be at most " + max + " characters");
        }
        return text;
    }

    private static BadRequestException invalidRating() {
        return new BadRequestException("rating must be a number from " + (int) MIN_RATING + " to " + (int) MAX_RATING);
    }
}
