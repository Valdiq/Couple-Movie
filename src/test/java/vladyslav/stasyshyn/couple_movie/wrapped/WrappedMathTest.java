package vladyslav.stasyshyn.couple_movie.wrapped;

import org.junit.jupiter.api.Test;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.exception.ForbiddenException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WrappedMathTest {

    private static WrappedRepository.Film film(String id, String year, String genre, String runtime) {
        return new WrappedRepository.Film(id, "Film " + id, null, year, genre, runtime, LocalDateTime.of(2025, 3, 1, 20, 0));
    }

    @Test
    void runtimesAreParsedAndNonsenseIgnored() {
        assertThat(WrappedMath.minutes("123 min")).isEqualTo(123);
        assertThat(WrappedMath.minutes("90min")).isEqualTo(90);
        assertThat(WrappedMath.minutes("N/A")).isNull();
        assertThat(WrappedMath.minutes(null)).isNull();
        assertThat(WrappedMath.minutes("0 min")).isNull();
        assertThat(WrappedMath.minutes("999 min")).isNull();
    }

    @Test
    void topGenresDecadesAndMoodsCountFilmsWithStableTies() {
        List<WrappedRepository.Film> films = List.of(
                film("1", "1999", "Drama, Sci-Fi", "120 min"),
                film("2", "1995", "Sci-Fi", "100 min"),
                film("3", "2024", "Comedy, Drama", "N/A"),
                film("4", "N/A", "N/A", null));
        assertThat(WrappedMath.topGenres(films, 3)).containsExactly(
                new WrappedReport.Share("Drama", 2, 50), new WrappedReport.Share("Sci-Fi", 2, 50),
                new WrappedReport.Share("Comedy", 1, 25));
        assertThat(WrappedMath.topDecades(films, 3)).containsExactly(
                new WrappedReport.Share("1990s", 2, 50), new WrappedReport.Share("2020s", 1, 25));
        Map<String, List<String>> moods = Map.of("happy", List.of("Comedy"), "curious", List.of("Sci-Fi", "Mystery"));
        assertThat(WrappedMath.topMoods(films, moods, 3)).containsExactly(
                new WrappedReport.Share("curious", 2, 50), new WrappedReport.Share("happy", 1, 25));
    }

    @Test
    void widestSpreadNeedsTwoPeopleAndAGapAndPrefersTheLatestTie() {
        LocalDateTime jan = LocalDateTime.of(2025, 1, 5, 0, 0);
        LocalDateTime may = LocalDateTime.of(2025, 5, 5, 0, 0);
        List<WrappedRepository.Rating> ratings = List.of(
                new WrappedRepository.Rating("a", "A", null, "2000", 1, 5.0, jan),
                new WrappedRepository.Rating("a", "A", null, "2000", 2, 2.0, jan),
                new WrappedRepository.Rating("b", "B", null, "2000", 1, 1.0, may),
                new WrappedRepository.Rating("b", "B", null, "2000", 2, 4.0, may),
                new WrappedRepository.Rating("c", "C", null, "2000", 1, 0.5, may),
                new WrappedRepository.Rating("d", "D", null, "2000", 1, 3.0, may),
                new WrappedRepository.Rating("d", "D", null, "2000", 2, 3.0, may));
        WrappedMath.Spread s = WrappedMath.widestSpread(ratings);
        assertThat(s.imdbId()).isEqualTo("b");
        assertThat(s.gap()).isEqualTo(3.0);
        assertThat(s.ratings()).containsEntry(1L, 1.0).containsEntry(2L, 4.0);
        assertThat(WrappedMath.widestSpread(ratings.subList(5, 7))).isNull();
        assertThat(WrappedMath.widestSpread(List.of())).isNull();
    }

    @Test
    void theLongestNightCountsAnEveningPastMidnightButNotAListFilledInLater() {
        LocalDateTime evening = LocalDateTime.of(2025, 5, 1, 19, 0);
        List<WrappedRepository.Film> films = new java.util.ArrayList<>(List.of(
                seen("a", "120 min", evening), seen("b", "100 min", evening.plusHours(7)),
                seen("c", "200 min", LocalDateTime.of(2025, 6, 1, 20, 0)), seen("d", "N/A", evening)));
        WrappedReport.LongestNight n = WrappedMath.longestNight(films);
        assertThat(n.date()).isEqualTo(LocalDate.of(2025, 5, 1));
        assertThat(n.minutes()).isEqualTo(220);
        assertThat(n.films()).extracting(WrappedReport.FilmRef::imdbId).containsExactly("a", "b");
        // Ten films marked as watched in one go are not one evening.
        for (int i = 0; i < 10; i++) {
            films.add(seen("x" + i, "90 min", LocalDateTime.of(2025, 8, 1, 12, 0)));
        }
        assertThat(WrappedMath.longestNight(films).date()).isEqualTo(LocalDate.of(2025, 5, 1));
        assertThat(WrappedMath.longestNight(List.of(seen("d", "N/A", evening)))).isNull();
    }

    @Test
    void theStricterCriticNeedsThreeRatingsFromTwoPeopleAndADifference() {
        LocalDateTime t = LocalDateTime.of(2025, 5, 1, 19, 0);
        List<WrappedRepository.Rating> ratings = new java.util.ArrayList<>();
        for (int i = 0; i < 3; i++) {
            ratings.add(new WrappedRepository.Rating("f" + i, "F", null, "2000", 7, 4.5, t));
            ratings.add(new WrappedRepository.Rating("f" + i, "F", null, "2000", 8, 3.0 + i * 0.5, t));
        }
        ratings.add(new WrappedRepository.Rating("f0", "F", null, "2000", 9, 1.0, t));
        assertThat(WrappedMath.critic(ratings, List.of(7L, 8L, 9L)).averages()).containsExactly(
                new WrappedReport.MemberAverage(1, 3.5, 3), new WrappedReport.MemberAverage(0, 4.5, 3));
        assertThat(WrappedMath.critic(ratings, List.of(7L, 9L))).isNull();
        assertThat(WrappedMath.critic(ratings, List.of(7L, 7L))).isNull();
    }

    private static WrappedRepository.Film seen(String id, String runtime, LocalDateTime at) {
        return new WrappedRepository.Film(id, id, null, "2000", "Drama", runtime, at);
    }

    @Test
    void compatibilityKeepsTheLastScoreOfEachMonth() {
        WrappedReport.Compatibility c = WrappedMath.compatibility(List.of(
                new WrappedRepository.Point(LocalDate.of(2025, 2, 1), 60),
                new WrappedRepository.Point(LocalDate.of(2025, 2, 20), 70),
                new WrappedRepository.Point(LocalDate.of(2025, 6, 2), 90),
                new WrappedRepository.Point(LocalDate.of(2025, 7, 2), 82)));
        assertThat(c.first()).isEqualTo(60);
        assertThat(c.last()).isEqualTo(82);
        assertThat(c.high()).isEqualTo(90);
        assertThat(c.months()).extracting(WrappedReport.MonthScore::month).containsExactly("2025-02", "2025-06", "2025-07");
        assertThat(c.months().get(0).score()).isEqualTo(70);
        assertThat(WrappedMath.compatibility(List.of())).isNull();
    }

    @Test
    void labelsFollowFixedRulesInPriorityOrderAtMostThree() {
        assertThat(WrappedMath.labels(new WrappedMath.Stats(60, 7000, 12, 20, "2010s", 10, 20, 8, 0, 85, 3.5, false)))
                .containsExactly("TASTE_TWINS", "OPPOSITES_ATTRACT", "WEEKLY_HABIT");
        assertThat(WrappedMath.labels(new WrappedMath.Stats(8, 900, 3, 60, "1970s", 0, 0, 0, 4, null, null, true)))
                .containsExactly("FAIR_DEALERS", "TIME_TRAVELLERS", "GENRE_LOYALISTS");
        assertThat(WrappedMath.labels(new WrappedMath.Stats(85, 0, 0, 0, null, 0, 0, 0, 0, 90, null, true)))
                .startsWith("ONE_MIND");
        assertThat(WrappedMath.labels(new WrappedMath.Stats(2, 200, 2, 50, "2010s", 0, 1, 0, 0, null, null, false)))
                .containsExactly("FIRST_CHAPTER");
        assertThat(WrappedMath.labels(new WrappedMath.Stats(7, 800, 4, 30, "2010s", 10, 1, 0, 0, 60, 1.0, false)))
                .containsExactly("MOVIE_BUDDIES");
    }

    // ------------------------------------------------------------------ periods

    @Test
    void aYearOpensOnDecemberFirstAndPastYearsAnyTime() {
        LocalDate nov30 = LocalDate.of(2026, 11, 30);
        LocalDate dec1 = LocalDate.of(2026, 12, 1);
        WrappedPeriod before = WrappedPeriod.resolve("2026", null, null, nov30, false);
        assertThat(before.ready()).isFalse();
        assertThat(before.availableFrom()).isEqualTo(dec1);
        assertThat(WrappedPeriod.resolve("2026", null, null, dec1, false).ready()).isTrue();
        assertThat(WrappedPeriod.resolve("2025", null, null, nov30, false).ready()).isTrue();
        assertThat(WrappedPeriod.resolve(null, null, null, nov30, false).year()).isEqualTo(2025);
        assertThat(WrappedPeriod.resolve(null, null, null, dec1, false).year()).isEqualTo(2026);
        WrappedPeriod p = WrappedPeriod.resolve("2025", null, null, nov30, false);
        assertThat(p.from()).isEqualTo(LocalDate.of(2025, 1, 1));
        assertThat(p.to()).isEqualTo(LocalDate.of(2025, 12, 31));
    }

    @Test
    void theOverrideOpensTheCurrentYearAndCustomRanges() {
        LocalDate june = LocalDate.of(2026, 6, 10);
        assertThat(WrappedPeriod.resolve("2026", null, null, june, true).ready()).isTrue();
        WrappedPeriod custom = WrappedPeriod.resolve(null, "2026-03-01", "2026-03-31", june, true);
        assertThat(custom.year()).isNull();
        assertThat(custom.from()).isEqualTo(LocalDate.of(2026, 3, 1));
        assertThat(custom.ready()).isTrue();
        assertThatThrownBy(() -> WrappedPeriod.resolve(null, "2026-03-01", "2026-03-31", june, false))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void badPeriodsAreRejectedAsBadRequests() {
        LocalDate today = LocalDate.of(2026, 12, 19);
        for (String year : new String[]{"abc", "20255", "1999", "2027", "-202"}) {
            assertThatThrownBy(() -> WrappedPeriod.resolve(year, null, null, today, true)).as(year)
                    .isInstanceOf(BadRequestException.class);
        }
        assertThatThrownBy(() -> WrappedPeriod.resolve(null, "2026-03-01", null, today, true)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> WrappedPeriod.resolve(null, "2026-03-31", "2026-03-01", today, true)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> WrappedPeriod.resolve(null, "2020-01-01", "2026-01-01", today, true)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> WrappedPeriod.resolve(null, "nope", "2026-01-01", today, true)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> WrappedPeriod.resolve("2025", "2026-01-01", "2026-01-02", today, true)).isInstanceOf(BadRequestException.class);
    }
}
