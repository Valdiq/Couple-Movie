package vladyslav.stasyshyn.couple_movie.loadtest;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoadTestGuardsTest {

    @Test
    void refusesToRunOnAProductionService() {
        assertThatThrownBy(() -> new LoadTestSeedService(null, null, null, null, new LoadTestProperties(true, 0),
                "couple-movie-api-production"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void recognisesOnlyTheReservedLoadTestAddresses() {
        assertThat(LoadTestUsers.isLoadTestEmail(LoadTestUsers.email(7))).isTrue();
        assertThat(LoadTestUsers.email(7)).isEqualTo("loadtest+007@example.invalid");
        assertThat(LoadTestUsers.isLoadTestEmail("loadtest+007@example.com")).isFalse();
        assertThat(LoadTestUsers.isLoadTestEmail("xloadtest+007@example.invalid")).isFalse();
        assertThat(LoadTestUsers.isLoadTestEmail("loadtest+abc@example.invalid")).isFalse();
        assertThat(LoadTestUsers.isLoadTestEmail(null)).isFalse();
        assertThat(new LoadTestProperties(false, 0).maxUsers()).isEqualTo(200);
    }
}
