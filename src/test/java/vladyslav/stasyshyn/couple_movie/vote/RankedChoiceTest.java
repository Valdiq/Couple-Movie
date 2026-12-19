package vladyslav.stasyshyn.couple_movie.vote;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** F-11: the instant-runoff count and its tie-breaks. */
class RankedChoiceTest {

    private static final List<String> ABC = List.of("A", "B", "C");

    @Test
    void aMajorityOfFirstChoicesWinsInTheFirstRound() {
        RankedChoice.Result r = RankedChoice.count(ABC, List.of(List.of("A", "B"), List.of("A"), List.of("B", "A")),
                Map.of(), 1L);
        assertThat(r.winner()).isEqualTo("A");
        assertThat(r.rounds()).hasSize(1);
        RankedChoice.Round first = r.rounds().get(0);
        assertThat(first.tallies()).containsExactly(Map.entry("A", 2), Map.entry("B", 1), Map.entry("C", 0));
        assertThat(first.winner()).isEqualTo("A");
        assertThat(first.eliminated()).isNull();
        assertThat(r.ballots()).isEqualTo(3);
    }

    @Test
    void theLastPlaceIsEliminatedAndItsBallotsMoveToTheNextChoice() {
        // A 2, B 2, C 1: C goes, its ballot moves to B, B wins 3 to 2.
        List<List<String>> ballots = List.of(List.of("A"), List.of("A", "B"), List.of("B", "A"), List.of("B"),
                List.of("C", "B"));
        RankedChoice.Result r = RankedChoice.count(ABC, ballots, Map.of(), 1L);
        assertThat(r.rounds()).hasSize(2);
        assertThat(r.rounds().get(0).eliminated()).isEqualTo("C");
        assertThat(r.rounds().get(0).tieBreak()).isNull();
        assertThat(r.rounds().get(1).tallies()).containsEntry("B", 3).containsEntry("A", 2).doesNotContainKey("C");
        assertThat(r.winner()).isEqualTo("B");
    }

    @Test
    void exhaustedBallotsDropOutOfTheMajority() {
        // A 2, B 2, C 1 (C only): C goes, its ballot is exhausted; 4 continuing ballots, A and B tie 2-2.
        // Tie-break 1: equal first choices; 2: taste fit favours A, so B is eliminated.
        List<List<String>> ballots = List.of(List.of("A"), List.of("A"), List.of("B"), List.of("B"), List.of("C"));
        RankedChoice.Result r = RankedChoice.count(ABC, ballots, Map.of("A", 0.6, "B", 0.2), 1L);
        assertThat(r.rounds().get(1).exhausted()).isEqualTo(1);
        assertThat(r.rounds().get(1).continuing()).isEqualTo(4);
        assertThat(r.rounds().get(1).eliminated()).isEqualTo("B");
        assertThat(r.rounds().get(1).tieBreak()).isEqualTo(RankedChoice.TieBreak.TASTE);
        assertThat(r.rounds().get(1).tied()).containsExactly("A", "B");
        assertThat(r.winner()).isEqualTo("A");
    }

    @Test
    void aTieForLastIsBrokenByFewerFirstChoicesFirst() {
        // Round 1: A 3, B 2, C 2 (no majority of 7). C eliminated? B and C tie at 2 with equal first choices, so
        // taste decides: C goes. Round 2: A 3, B 4 -> B wins. Then a later tie between A (3 first choices) and a
        // candidate with fewer first choices is broken by first choices.
        List<List<String>> ballots = List.of(List.of("A"), List.of("A"), List.of("A"), List.of("B"), List.of("B"),
                List.of("C", "B"), List.of("C", "B"));
        RankedChoice.Result r = RankedChoice.count(ABC, ballots, Map.of("B", 0.5, "C", 0.1), 1L);
        assertThat(r.rounds().get(0).eliminated()).isEqualTo("C");
        assertThat(r.winner()).isEqualTo("B");

        // D 1 first choice; in round 2 A and D tie at 2 (D got a transfer): A had 2 first choices, D 1 -> D goes.
        List<String> abcd = List.of("A", "B", "C", "D");
        List<List<String>> second = List.of(List.of("A"), List.of("A"), List.of("B"), List.of("B"), List.of("B"),
                List.of("C", "D"), List.of("D"));
        RankedChoice.Result r2 = RankedChoice.count(abcd, second, Map.of("D", 0.9, "A", 0.0), 1L);
        // Round 1: A 2, B 3, C 1, D 1 -> C and D tie with 1 first choice each; taste keeps D, C goes.
        assertThat(r2.rounds().get(0).eliminated()).isEqualTo("C");
        assertThat(r2.rounds().get(0).tieBreak()).isEqualTo(RankedChoice.TieBreak.TASTE);
        // Round 2: A 2, B 3, D 2 -> A and D tie; A had 2 first choices, D 1 -> D goes despite the better taste fit.
        assertThat(r2.rounds().get(1).eliminated()).isEqualTo("D");
        assertThat(r2.rounds().get(1).tieBreak()).isEqualTo(RankedChoice.TieBreak.FIRST_CHOICES);
    }

    @Test
    void aFullTieFallsToTheSeededDrawWhichIsRepeatable() {
        List<List<String>> ballots = List.of(List.of("A"), List.of("B"));
        RankedChoice.Result once = RankedChoice.count(List.of("A", "B"), ballots, Map.of(), 42L);
        RankedChoice.Result again = RankedChoice.count(List.of("A", "B"), ballots, Map.of(), 42L);
        assertThat(once.rounds().get(0).tieBreak()).isEqualTo(RankedChoice.TieBreak.DRAW);
        assertThat(once.winner()).isEqualTo(again.winner()).isIn("A", "B");
        // Some seed gives the other result: the draw is not fixed by name order.
        boolean other = false;
        for (long seed = 0; seed < 50 && !other; seed++) {
            other = !RankedChoice.count(List.of("A", "B"), ballots, Map.of(), seed).winner().equals(once.winner());
        }
        assertThat(other).isTrue();
        assertThat(RankedChoice.drawOrder(42L, "A")).isEqualTo(RankedChoice.drawOrder(42L, "A"));
    }

    @Test
    void noBallotsMeansNoWinner() {
        RankedChoice.Result r = RankedChoice.count(ABC, List.of(), Map.of(), 7L);
        assertThat(r.winner()).isNull();
        assertThat(r.rounds()).isEmpty();
        assertThat(r.ballots()).isZero();
    }

    @Test
    void unknownAndRepeatedEntriesOnABallotAreIgnored() {
        RankedChoice.Result r = RankedChoice.count(ABC, List.of(List.of("X", "B", "B"), List.of("B")), Map.of(), 1L);
        assertThat(r.winner()).isEqualTo("B");
        assertThat(r.rounds().get(0).tallies()).containsEntry("B", 2);
    }

    @Test
    void aCandidateNobodyRankedGoesFirstThenTheTieIsDrawn() {
        RankedChoice.Result r = RankedChoice.count(ABC, List.of(List.of("A"), List.of("B")), Map.of(), 3L);
        assertThat(r.rounds().get(0).eliminated()).isEqualTo("C");
        assertThat(r.rounds().get(0).tieBreak()).isNull();
        assertThat(r.rounds().get(1).tieBreak()).isEqualTo(RankedChoice.TieBreak.DRAW);
        assertThat(r.rounds()).hasSize(3);
        assertThat(r.winner()).isIn("A", "B");
    }

    @Test
    void eightCandidatesNeedAtMostSevenEliminations() {
        List<String> eight = List.of("A", "B", "C", "D", "E", "F", "G", "H");
        List<List<String>> ballots = eight.stream().map(List::of).toList();
        RankedChoice.Result r = RankedChoice.count(eight, ballots, Map.of(), 9L);
        assertThat(r.rounds()).hasSize(8);
        assertThat(r.rounds().get(7).winner()).isEqualTo(r.winner());
        assertThat(r.rounds().stream().filter(x -> x.eliminated() != null)).hasSize(7);
        assertThat(r.rounds()).allMatch(x -> x.eliminated() == null || x.tieBreak() == RankedChoice.TieBreak.DRAW);
    }
}
