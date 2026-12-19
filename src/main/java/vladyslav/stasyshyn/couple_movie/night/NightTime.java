package vladyslav.stasyshyn.couple_movie.night;

import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;

/**
 * F-12: the time rules of a movie night. A night is planned at a wall-clock time in an IANA zone; the server keeps
 * both that and the UTC instant. A time that does not exist on that day (the clocks jump forward) is refused when
 * someone picks it; an ambiguous one (the clocks go back) takes the earlier, summer-time offset. A weekly repeat adds
 * a week to the wall-clock time, so a 20:00 night stays at 20:00 after a daylight-saving change.
 */
public final class NightTime {

    static final int MAX_ZONE = 64;

    private NightTime() {
    }

    /** A valid zone id (for example {@code Europe/Warsaw}, {@code UTC}); 400 otherwise. */
    public static ZoneId zone(String id) {
        if (id == null || id.isBlank() || id.length() > MAX_ZONE) {
            throw new BadRequestException("INVALID_TIME_ZONE", "Pick a time zone.");
        }
        try {
            return ZoneId.of(id.trim());
        } catch (DateTimeException e) {
            throw new BadRequestException("INVALID_TIME_ZONE", "Unknown time zone.");
        }
    }

    /** {@code 2026-12-24T20:00} (seconds allowed, dropped); 400 otherwise. */
    public static LocalDateTime local(String value) {
        if (value == null || value.length() > 32) {
            throw new BadRequestException("INVALID_TIME", "Pick a date and a time.");
        }
        try {
            return LocalDateTime.parse(value.trim()).truncatedTo(ChronoUnit.MINUTES);
        } catch (DateTimeParseException e) {
            throw new BadRequestException("INVALID_TIME", "Pick a date and a time.");
        }
    }

    /** The UTC instant of a wall-clock time someone picked; a time in a daylight-saving gap is refused. */
    public static LocalDateTime toUtcStrict(LocalDateTime local, ZoneId zone) {
        ZonedDateTime at = ZonedDateTime.ofLocal(local, zone, null);
        if (!at.toLocalDateTime().equals(local)) {
            throw new BadRequestException("TIME_SKIPPED",
                    "That time does not exist on that day because the clocks change. Pick another time.");
        }
        return at.withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }

    /** The UTC instant of a wall-clock time; a time in a gap moves forward by the gap (used for weekly repeats). */
    public static LocalDateTime toUtc(LocalDateTime local, ZoneId zone) {
        return ZonedDateTime.ofLocal(local, zone, null).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }

    /** The wall-clock time in {@code zone} of a UTC instant. */
    public static LocalDateTime toLocal(LocalDateTime utc, ZoneId zone) {
        return utc.atOffset(ZoneOffset.UTC).atZoneSameInstant(zone).toLocalDateTime();
    }

    /** The next weekly night: the same wall-clock time a week later. */
    public static LocalDateTime nextWeek(LocalDateTime local) {
        return local.plusWeeks(1);
    }

    /** Rounds a UTC time up to the next full or half hour (a night made from a vote). */
    public static LocalDateTime nextHalfHour(LocalDateTime utc) {
        LocalDateTime floor = utc.truncatedTo(ChronoUnit.HOURS).plusMinutes(utc.getMinute() >= 30 ? 30 : 0);
        return floor.equals(utc) ? utc : floor.plusMinutes(30);
    }
}
