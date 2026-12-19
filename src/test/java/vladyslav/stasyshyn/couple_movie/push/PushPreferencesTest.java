package vladyslav.stasyshyn.couple_movie.push;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** F-07: both sealed-rating notifications follow the one "sealed ratings" switch. */
class PushPreferencesTest {

    @Test
    void sealedRatingCategoriesFollowTheirSwitch() {
        PushRepository.Preferences off = new PushRepository.Preferences(true, true, true, true, false);
        assertThat(off.allows(PushCategory.SEALED_RATING)).isFalse();
        assertThat(off.allows(PushCategory.RATINGS_REVEALED)).isFalse();
        assertThat(off.allows(PushCategory.LIVE_MATCH)).isTrue();
        assertThat(PushRepository.Preferences.ALL_ON.allows(PushCategory.RATINGS_REVEALED)).isTrue();
    }
}
