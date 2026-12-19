package vladyslav.stasyshyn.couple_movie.taste;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** F-06: the compatibility math on its own. */
class TasteMathTest {

    @Test
    void ratingsMapToPreferencesAndUnratedFavouritesAreAMildLike() {
        assertThat(TasteMath.preference(5.0)).isEqualTo(1.0);
        assertThat(TasteMath.preference(0.5)).isEqualTo(-1.0);
        assertThat(TasteMath.preference(2.75)).isEqualTo(0.0);
        assertThat(TasteMath.preference(null)).isEqualTo(0.5);
    }

    @Test
    void identicalTastesScoreHighAndOppositeTastesScoreLow() {
        TasteMath.Person a = person(1, film("t1", "Thriller", "1995", 5.0), film("t2", "Thriller", "1997", 4.5),
                film("t3", "Thriller, Crime", "1999", 5.0), film("t4", "Crime", "1994", 4.0),
                film("t5", "Mystery", "1998", 4.5));
        TasteMath.Person same = person(2, film("t1", "Thriller", "1995", 5.0), film("t2", "Thriller", "1997", 4.5),
                film("t3", "Thriller, Crime", "1999", 5.0), film("t4", "Crime", "1994", 4.0),
                film("t5", "Mystery", "1998", 4.5));
        TasteMath.Person opposite = person(3, film("t1", "Thriller", "1995", 0.5), film("t2", "Thriller", "1997", 1.0),
                film("r1", "Romance", "2015", 5.0), film("r2", "Comedy, Romance", "2018", 5.0),
                film("r3", "Animation", "2012", 4.5));

        TasteMath.PairScore twins = TasteMath.pair(a, same);
        TasteMath.PairScore apart = TasteMath.pair(a, opposite);
        assertThat(twins.score()).isEqualTo(100);
        assertThat(twins.coRated()).isEqualTo(5);
        assertThat(apart.score()).isLessThan(25);
        assertThat(apart.genre()).isZero();
        assertThat(apart.ratings()).isCloseTo(1 - 4.0 / 4.5, within(1e-9));
    }

    @Test
    void scoresStayBetweenZeroAndHundredAndAreSymmetric() {
        TasteMath.Person a = person(1, film("a", "Drama", "2001", 3.0), film("b", "Horror", "1980", null));
        TasteMath.Person b = person(2, film("a", "Drama", "2001", 1.0), film("c", "Drama", "2005", 4.0));
        int ab = TasteMath.pair(a, b).score();
        assertThat(ab).isBetween(0, 100).isEqualTo(TasteMath.pair(b, a).score());
    }

    @Test
    void embeddingSimilarityCountsWhenBothHaveVectors() {
        Map<String, TasteMath.Signal> films = films(film("x", "Drama", "2000", null));
        TasteMath.Person a = new TasteMath.Person(1, "A", films, new float[]{1, 0, 0});
        TasteMath.Person close = new TasteMath.Person(2, "B", films, new float[]{1, 0, 0});
        TasteMath.Person far = new TasteMath.Person(3, "C", films, new float[]{-1, 0, 0});
        TasteMath.Person none = new TasteMath.Person(4, "D", films, null);
        assertThat(TasteMath.pair(a, close).vector()).isEqualTo(1.0);
        assertThat(TasteMath.pair(a, far).vector()).isEqualTo(0.0);
        assertThat(TasteMath.pair(a, close).score()).isGreaterThan(TasteMath.pair(a, far).score());
        assertThat(TasteMath.pair(a, none).vector()).isNull();
    }

    @Test
    void coldStartNeedsFiveFilmsPerPersonAndAGroupNeedsTwoReadyMembers() {
        TasteMath.Person four = person(1, film("1", "Drama", "2000", 4.0), film("2", "Drama", "2000", 4.0),
                film("3", "Drama", "2000", 4.0), film("4", "Drama", "2000", 4.0));
        TasteMath.Person five = person(2, film("1", "Drama", "2000", 4.0), film("2", "Drama", "2000", 4.0),
                film("3", "Drama", "2000", 4.0), film("4", "Drama", "2000", 4.0), film("5", "Drama", "2000", 4.0));
        assertThat(four.ready()).isFalse();
        assertThat(five.ready()).isTrue();
        assertThat(TasteMath.groupScore(List.of(four, five))).isNull();
        assertThat(TasteMath.groupScore(List.of(five, five, four))).isEqualTo(100);
    }

    @Test
    void reasonsNameTheSharedGenreAndSharedFavourites() {
        TasteMath.Person a = person(1, film("t1", "Thriller", "1995", 5.0), film("t2", "Thriller", "1997", 5.0),
                film("d1", "Drama", "2010", 4.0));
        TasteMath.Person b = person(2, film("t1", "Thriller", "1995", 4.5), film("t2", "Thriller", "1996", 4.0),
                film("c1", "Comedy", "2010", 4.0));
        List<TasteMath.Reason> reasons = TasteMath.reasons(List.of(a, b));
        assertThat(reasons).hasSize(2);
        assertThat(reasons.get(0).type()).isEqualTo("SHARED_GENRE");
        assertThat(reasons.get(0).genre()).isEqualTo("Thriller");
        assertThat(reasons.get(1).type()).isEqualTo("SHARED_FAVOURITES");
        assertThat(reasons.get(1).count()).isEqualTo(2);

        TasteMath.Person c = person(3, film("h1", "Horror", "1980", 5.0));
        TasteMath.Person d = person(4, film("r1", "Romance", "2020", 5.0));
        assertThat(TasteMath.reasons(List.of(c, d))).extracting(TasteMath.Reason::type)
                .containsExactly("DIFFERENT_TASTES");
    }

    @Test
    void sharesBridgesAndPeopleOverlaps() {
        TasteMath.Film shared = new TasteMath.Film("s", "Shared", null, "2000", List.of("Drama"),
                List.of("Jane Director"), List.of("Ann Actor", "Bob Actor"));
        TasteMath.Film other = new TasteMath.Film("o", "Other", null, "2001", List.of("Comedy"),
                List.of("Jane Director"), List.of("Bob Actor"));
        TasteMath.Person a = new TasteMath.Person(1, "A", films(new TasteMath.Signal(shared, 5.0),
                new TasteMath.Signal(film("b1", "Comedy", "1990", 4.5).film(), 4.5)), null);
        TasteMath.Person b = new TasteMath.Person(2, "B", films(new TasteMath.Signal(other, 4.0),
                new TasteMath.Signal(film("b2", "Drama", "1990", 2.0).film(), 2.0)), null);

        List<TasteMath.Share> genres = TasteMath.shares(List.of(TasteMath.genreWeights(a), TasteMath.genreWeights(b)), 8);
        assertThat(genres).extracting(TasteMath.Share::key).containsExactlyInAnyOrder("Drama", "Comedy");
        assertThat(genres.stream().filter(s -> s.key().equals("Comedy")).findFirst().orElseThrow().percents())
                .containsExactly(44, 100);

        List<TasteMath.Bridge> bridges = TasteMath.bridges(List.of(a, b), 3, 6);
        assertThat(bridges).extracting(TasteMath.Bridge::imdbId).containsExactly("s", "b1", "o");
        assertThat(bridges).extracting(TasteMath.Bridge::lovedBy).containsExactly(0, 0, 1);

        List<TasteMath.PersonOverlap> people = TasteMath.people(List.of(a, b), 6);
        assertThat(people).extracting(TasteMath.PersonOverlap::name).containsExactly("Jane Director", "Bob Actor");
        assertThat(people.get(0).role()).isEqualTo("DIRECTOR");
    }

    @Test
    void moodsAddUpTheirGenresCaseInsensitively() {
        Map<String, Double> genres = Map.of("Thriller", 2.0, "Romance", 1.0);
        Map<String, List<String>> moods = Map.of("thrilling", List.of("thriller", "action"),
                "romantic", List.of("romance"), "cozy", List.of("family"));
        assertThat(TasteMath.moodWeights(genres, moods)).containsOnly(Map.entry("thrilling", 2.0),
                Map.entry("romantic", 1.0));
    }

    @Test
    void decadesComeFromTheFirstFourDigits() {
        assertThat(TasteMath.decade("1994")).isEqualTo("1990s");
        assertThat(TasteMath.decade("2010–2014")).isEqualTo("2010s");
        assertThat(TasteMath.decade("N/A")).isNull();
        assertThat(TasteMath.decade(null)).isNull();
    }

    @Test
    void surpriseReasonsNameTheSharedGenreAndTheMostSimilarFilmBothLiked() {
        TasteMath.Person a = person(1, film("t1", "Thriller, Crime", "1995", 5.0), film("t2", "Thriller", "1997", 4.5),
                film("c1", "Comedy", "2001", 5.0));
        TasteMath.Person b = person(2, film("t1", "Thriller, Crime", "1995", 4.5), film("t3", "Thriller", "2003", 4.0),
                film("r1", "Romance", "2010", 5.0));
        TasteMath.Film pick = new TasteMath.Film("p1", "Pick", null, "2020", List.of("Crime", "Thriller"),
                List.of(), List.of());

        List<TasteMath.Why> why = TasteMath.why(List.of(a, b), pick);

        assertThat(why).hasSize(2);
        assertThat(why.get(0).type()).isEqualTo("GENRE");
        assertThat(why.get(0).genre()).isEqualTo("Thriller");
        assertThat(why.get(0).people()).containsExactly(1L, 2L);
        // t1 shares two genres and both liked it, so it beats t2 and t3 that only one of them liked.
        assertThat(why.get(1).type()).isEqualTo("SIMILAR");
        assertThat(why.get(1).title()).isEqualTo("Film t1");
        assertThat(why.get(1).people()).containsExactly(1L, 2L);
    }

    @Test
    void surpriseReasonsFallBackToPopularWithoutAnyMatchingTaste() {
        TasteMath.Person a = person(1, film("c1", "Comedy", "2001", 5.0));
        TasteMath.Person b = person(2);
        TasteMath.Film pick = new TasteMath.Film("p1", "Pick", null, "2020", List.of("Horror"), List.of(), List.of());

        assertThat(TasteMath.why(List.of(a, b), pick)).extracting(TasteMath.Why::type).containsExactly("POPULAR");
        // A disliked film is never offered as "like".
        TasteMath.Person hater = person(3, film("h1", "Horror, Mystery", "2001", 1.0));
        assertThat(TasteMath.why(List.of(hater), new TasteMath.Film("p2", "P", null, "2020",
                List.of("Horror", "Mystery"), List.of(), List.of()))).extracting(TasteMath.Why::type)
                .containsExactly("POPULAR");
    }

    // ---------------------------------------------------------------- helpers

    private static TasteMath.Signal film(String id, String genres, String year, Double rating) {
        return new TasteMath.Signal(new TasteMath.Film(id, "Film " + id, null, year,
                TasteRepository.split(genres, 6), List.of(), List.of()), rating);
    }

    private static Map<String, TasteMath.Signal> films(TasteMath.Signal... signals) {
        Map<String, TasteMath.Signal> out = new LinkedHashMap<>();
        for (TasteMath.Signal s : signals) {
            out.put(s.film().imdbId(), s);
        }
        return out;
    }

    private static TasteMath.Person person(long id, TasteMath.Signal... signals) {
        return new TasteMath.Person(id, "P" + id, films(signals), null);
    }
}
