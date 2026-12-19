package vladyslav.stasyshyn.couple_movie.taste;

import java.util.List;

/**
 * F-06: what the compatibility panel shows. The score, its reasons and its history are free; {@code insights} is
 * filled only when the plan unlocks them (Duo for a couple, the host's Group plan for a group), otherwise
 * {@code teaser} carries counts only, so the locked preview has something real to promise without revealing it.
 *
 * @param status   READY, or COLD_START when someone has fewer than {@code minFilms} films (score is then null)
 * @param change   score now minus the score a week or more ago, null without such a day
 * @param unlockPlan the plan that unlocks the insights: DUO or GROUP
 */
public record TasteReport(String status, Integer score, Integer change, List<Member> members, int minFilms,
                          List<TasteMath.Reason> reasons, List<TasteRepository.Point> history,
                          boolean insightsUnlocked, String unlockPlan, Insights insights, Teaser teaser) {

    /** A member as other members may see them: id, first name (or username), how many films they have. */
    public record Member(long id, String name, int films, boolean ready, boolean you) {
    }

    /** Shares and overlaps list per-member values in the order of {@code members}. */
    public record Insights(List<TasteMath.Share> genres, List<TasteMath.Share> decades, List<TasteMath.Share> moods,
                           List<TasteMath.Bridge> bridges, List<TasteMath.PersonOverlap> people,
                           Pick matchOfTheWeek) {
    }

    public record Pick(String imdbId, String title, String poster, String year, List<String> genres) {
    }

    /** What is waiting behind the lock: shared genres, bridge films, shared directors and actors. */
    public record Teaser(int sharedGenres, int bridges, int people) {
    }
}
