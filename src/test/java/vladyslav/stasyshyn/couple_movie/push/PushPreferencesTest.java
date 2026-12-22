package vladyslav.stasyshyn.couple_movie.push;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** F-07: both sealed-rating notifications follow the one "sealed ratings" switch. */
class PushPreferencesTest {

    @Test
    void sealedRatingCategoriesFollowTheirSwitch() {
        PushRepository.Preferences off = new PushRepository.Preferences(true, true, true, true, false, true, true, true, true);
        assertThat(off.allows(PushCategory.SEALED_RATING)).isFalse();
        assertThat(off.allows(PushCategory.RATINGS_REVEALED)).isFalse();
        assertThat(off.allows(PushCategory.LIVE_MATCH)).isTrue();
        assertThat(PushRepository.Preferences.ALL_ON.allows(PushCategory.RATINGS_REVEALED)).isTrue();
    }

    @Test
    void groupVoteCategoriesFollowTheirSwitch() {
        PushRepository.Preferences off = new PushRepository.Preferences(true, true, true, true, true, false, true, true, true);
        assertThat(off.allows(PushCategory.GROUP_VOTE_STARTED)).isFalse();
        assertThat(off.allows(PushCategory.GROUP_VOTE_REMINDER)).isFalse();
        assertThat(off.allows(PushCategory.GROUP_VOTE_RESULT)).isFalse();
        assertThat(off.allows(PushCategory.SEALED_RATING)).isTrue();
    }

    @Test
    void movieNightCategoriesFollowTheirSwitch() {
        PushRepository.Preferences off = new PushRepository.Preferences(true, true, true, true, true, true, false, true, true);
        for (PushCategory c : new PushCategory[]{PushCategory.MOVIE_NIGHT_PLANNED, PushCategory.MOVIE_NIGHT_CHANGED,
                PushCategory.MOVIE_NIGHT_CANCELLED, PushCategory.MOVIE_NIGHT_DAY, PushCategory.MOVIE_NIGHT_HOUR,
                PushCategory.MOVIE_NIGHT_AFTER}) {
            assertThat(off.allows(c)).as(c.name()).isFalse();
            assertThat(PushRepository.Preferences.ALL_ON.allows(c)).as(c.name()).isTrue();
        }
        assertThat(off.allows(PushCategory.GROUP_VOTE_RESULT)).isTrue();
    }

    @Test
    void wrappedFollowsItsSwitch() {
        PushRepository.Preferences off = new PushRepository.Preferences(true, true, true, true, true, true, true, false, true);
        assertThat(off.allows(PushCategory.WRAPPED_READY)).isFalse();
        assertThat(PushRepository.Preferences.ALL_ON.allows(PushCategory.WRAPPED_READY)).isTrue();
        assertThat(off.allows(PushCategory.MOVIE_NIGHT_DAY)).isTrue();
    }
}
