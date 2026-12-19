package vladyslav.stasyshyn.couple_movie.wrapped;

import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.exception.ForbiddenException;

import java.time.LocalDate;
import java.time.Month;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;

/**
 * F-08: which period a request asks for. A year's Wrapped opens on December 1 of that year (UTC) and stays open;
 * past years open any time. A custom range, or the current year before December, needs the preview override (an
 * admin, or {@code app.wrapped.preview-any-period} on a test or local setup).
 *
 * @param to            inclusive
 * @param year          null for a custom range
 * @param ready         false = the current year before December 1
 * @param availableFrom the day the year opens
 */
public record WrappedPeriod(LocalDate from, LocalDate to, Integer year, boolean ready, LocalDate availableFrom) {

    public static final int FIRST_YEAR = 2000;
    static final long MAX_DAYS = 1096;

    /** The newest year that can be opened today. */
    public static int latestYear(LocalDate today, boolean override) {
        return override || !today.isBefore(opens(today.getYear())) ? today.getYear() : today.getYear() - 1;
    }

    public static LocalDate opens(int year) {
        return LocalDate.of(year, Month.DECEMBER, 1);
    }

    /**
     * @param year a year ("2025"), or null for the newest one that can be opened
     * @param from with {@code to}: a custom range (ISO dates, inclusive), preview only
     */
    public static WrappedPeriod resolve(String year, String from, String to, LocalDate today, boolean override) {
        if (from != null || to != null) {
            if (!override) {
                throw new ForbiddenException("PREVIEW_NOT_ALLOWED", "Only a whole year can be opened.");
            }
            if (from == null || to == null || year != null) {
                throw new BadRequestException("WRAPPED_PERIOD_INVALID", "Give both from and to, without a year.");
            }
            LocalDate f = date(from);
            LocalDate t = date(to);
            if (t.isBefore(f) || ChronoUnit.DAYS.between(f, t) >= MAX_DAYS || f.getYear() < FIRST_YEAR) {
                throw new BadRequestException("WRAPPED_PERIOD_INVALID", "The range must run forwards and span at most three years.");
            }
            return new WrappedPeriod(f, t, null, true, null);
        }
        int y;
        if (year == null || year.isBlank()) {
            y = latestYear(today, override);
        } else {
            String v = year.trim();
            if (v.length() != 4 || !v.chars().allMatch(Character::isDigit)) {
                throw new BadRequestException("WRAPPED_PERIOD_INVALID", "The year must look like 2025.");
            }
            y = Integer.parseInt(v);
        }
        if (y < FIRST_YEAR || y > today.getYear()) {
            throw new BadRequestException("WRAPPED_PERIOD_INVALID", "There is no Wrapped for that year.");
        }
        boolean ready = y <= latestYear(today, override);
        return new WrappedPeriod(LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31), y, ready, opens(y));
    }

    private static LocalDate date(String value) {
        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeParseException | NullPointerException e) {
            throw new BadRequestException("WRAPPED_PERIOD_INVALID", "Dates must look like 2025-01-31.");
        }
    }
}
