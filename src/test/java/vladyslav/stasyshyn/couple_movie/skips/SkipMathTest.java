package vladyslav.stasyshyn.couple_movie.skips;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** F-09: decay, the neighbour and genre penalties, and the rerank. */
class SkipMathTest {

    @Test
    void aSkipFadesWithItsHalfLife() {
        assertThat(SkipMath.decay(0, 30)).isEqualTo(1.0);
        assertThat(SkipMath.decay(30, 30)).isCloseTo(0.5, within(1e-9));
        assertThat(SkipMath.decay(90, 30)).isCloseTo(0.125, within(1e-9));
        assertThat(SkipMath.decay(-5, 30)).isEqualTo(1.0);
    }

    @Test
    void closeNeighboursOfHeavySkipsArePushedDownAndSeveralCompound() {
        Map<String, Double> fresh = Map.of("s1", 1.0, "s2", 1.0);
        double far = SkipMath.neighbourPenalty(Map.of("s1", 0.3), fresh);
        double near = SkipMath.neighbourPenalty(Map.of("s1", 0.95), fresh);
        double twoNear = SkipMath.neighbourPenalty(Map.of("s1", 0.95, "s2", 0.95), fresh);
        assertThat(far).isZero();
        assertThat(near).isGreaterThan(0.7);
        assertThat(twoNear).isGreaterThan(near).isLessThan(1.0);
        // An old (decayed) skip pushes less than a fresh one.
        assertThat(SkipMath.neighbourPenalty(Map.of("s1", 0.95), Map.of("s1", 0.125))).isLessThan(near / 4);
    }

    @Test
    void anOftenSkippedGenreIsPushedDownButNeverExcluded() {
        Map<String, Double> weights = Map.of("horror", 6.0, "drama", 1.0);
        double horror = SkipMath.genrePenalty(Set.of("horror", "comedy"), weights, 7.0);
        double drama = SkipMath.genrePenalty(Set.of("drama"), weights, 7.0);
        assertThat(horror).isGreaterThan(drama).isLessThanOrEqualTo(SkipMath.GENRE_MAX);
        assertThat(SkipMath.genrePenalty(Set.of("comedy"), weights, 7.0)).isZero();
        assertThat(SkipMath.genrePenalty(Set.of(), weights, 7.0)).isZero();
    }

    @Test
    void rerankMovesPenalisedFilmsDownAndKeepsTheRestInOrder() {
        List<String> ranked = List.of("a", "b", "c", "d", "e");
        assertThat(SkipMath.rerank(ranked, Map.of())).containsExactly("a", "b", "c", "d", "e");
        assertThat(SkipMath.rerank(ranked, Map.of("a", 0.9))).containsExactly("b", "c", "d", "a", "e");
        // A small penalty moves a film a little, not to the end.
        assertThat(SkipMath.rerank(ranked, Map.of("a", 0.3))).containsExactly("b", "a", "c", "d", "e");
        assertThat(SkipMath.combine(0.5, 0.5)).isCloseTo(0.75, within(1e-9));
    }
}
