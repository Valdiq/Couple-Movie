package vladyslav.stasyshyn.couple_movie.interest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.config.JwtService;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.limits.EntitlementService;
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Asking for a paid plan while payments are closed, the free unlock, and the owner's statistics page. */
@SpringBootTest(properties = {"app.plan-limits.free.favorites=1", "app.rate-limit.enabled=false"})
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class PlanInterestIntegrationTest {

    @Container
    @SuppressWarnings("resource")
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(DockerImageName.parse("pgvector/pgvector:pg15").asCompatibleSubstituteFor("postgres"))
            .withDatabaseName("couple_movie_test")
            .withUsername("test")
            .withPassword("test");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @MockBean
    private OmdbService omdbService;
    @MockBean
    private EmailService emailService;

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JwtService jwt;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private UserRepository users;
    @Autowired private EntitlementService entitlements;

    private static final AtomicInteger SEQ = new AtomicInteger();

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM plan_interest");
        jdbc.update("DELETE FROM usage_events");
    }

    @Test
    void askingForAPlanNotesTheWishAndChargesNothing() throws Exception {
        User u = user(Role.USER);
        send(post("/api/v1/plan-interest/press"), u, "{\"plan\":\"DUO\",\"period\":\"YEAR\",\"source\":\"AI_CHAT\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.emailMe").value(false))
                .andExpect(jsonPath("$.unlockAvailable").value(true))
                .andExpect(jsonPath("$.unlockDays").value(21));
        assertThat(reload(u).getSubscriptionPlan()).isEqualTo(SubscriptionPlan.FREE);

        send(put("/api/v1/plan-interest/notify"), u, "{\"plan\":\"DUO\",\"on\":true}").andExpect(jsonPath("$.emailMe").value(true));
        send(put("/api/v1/plan-interest/answer"), u, "{\"plan\":\"DUO\",\"answer\":\"  A shared diary  \"}")
                .andExpect(jsonPath("$.answer").value("A shared diary")).andExpect(jsonPath("$.emailMe").value(true));
        // One consent per person: seen from another plan, and switched off for all of them.
        send(post("/api/v1/plan-interest/press"), u, "{\"plan\":\"SOLO\",\"period\":\"MONTH\"}").andExpect(jsonPath("$.emailMe").value(true));
        send(put("/api/v1/plan-interest/notify"), u, "{\"plan\":\"SOLO\",\"on\":false}").andExpect(jsonPath("$.emailMe").value(false));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM plan_interest WHERE notify_at IS NOT NULL", Integer.class)).isZero();
        send(put("/api/v1/plan-interest/answer"), u, "{\"plan\":\"DUO\",\"answer\":\" \"}").andExpect(jsonPath("$.answer").isEmpty());

        send(put("/api/v1/plan-interest/answer"), u, "{\"plan\":\"DUO\",\"answer\":\"" + "x".repeat(501) + "\"}").andExpect(status().isBadRequest());
        send(post("/api/v1/plan-interest/press"), u, "{\"plan\":\"GOLD\",\"period\":\"MONTH\"}").andExpect(status().isBadRequest());
        send(post("/api/v1/plan-interest/press"), u, "{\"plan\":\"DUO\"}").andExpect(status().isBadRequest());
    }

    @Test
    void theFreeUnlockRunsOncePerAccountAndEndsByItself() throws Exception {
        User a = user(Role.USER);
        User b = user(Role.USER);
        link(a, b);
        send(post("/api/v1/plan-interest/unlock"), a, "{\"plan\":\"DUO\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("DUO"))
                .andExpect(jsonPath("$.unlockPlan").value("DUO"))
                .andExpect(jsonPath("$.trialActive").value(false))
                .andExpect(jsonPath("$.us.upgraded").value(true));
        assertThat(reload(a).getPlanUnlockEndsAt()).isBetween(now().plusDays(21).minusMinutes(5), now().plusDays(21).plusMinutes(5));
        assertThat(entitlements.forUser(reload(b)).coveredByPartnerDuo()).isTrue();
        send(post("/api/v1/plan-interest/unlock"), a, "{\"plan\":\"DUO\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_HAS_PLAN"));
        send(post("/api/v1/plan-interest/unlock"), a, "{\"plan\":\"GROUP\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("UNLOCK_USED"));

        // Saving a stale copy does not give the unlock back.
        User stale = reload(a);
        stale.setPlanUnlockEndsAt(null);
        users.save(stale);
        assertThat(reload(a).getPlanUnlockEndsAt()).isNotNull();

        jdbc.update("UPDATE users SET plan_unlock_ends_at = ? WHERE id = ?", now().minusMinutes(1), a.getId());
        assertThat(entitlements.forUser(reload(a)).plan()).isEqualTo("FREE");
        assertThat(entitlements.forUser(reload(a)).unlockPlan()).isNull();
        assertThat(entitlements.forUser(reload(b)).coveredByPartnerDuo()).isFalse();
        send(post("/api/v1/plan-interest/press"), a, "{\"plan\":\"SOLO\",\"period\":\"MONTH\"}").andExpect(jsonPath("$.unlockAvailable").value(false));
    }

    @Test
    void soloAndGroupUnlocksOpenTheirOwnSpaces() throws Exception {
        User solo = user(Role.USER);
        send(post("/api/v1/plan-interest/unlock"), solo, "{\"plan\":\"SOLO\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("SOLO")).andExpect(jsonPath("$.me.upgraded").value(true))
                .andExpect(jsonPath("$.me.createGroup").value(false));
        User host = user(Role.USER);
        send(post("/api/v1/group-watch"), host, "{\"name\":\"Friday\"}").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.limit").value("CREATE_GROUP")).andExpect(jsonPath("$.plans[0]").value("GROUP"));
        send(post("/api/v1/plan-interest/unlock"), host, "{\"plan\":\"GROUP\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("FREE")).andExpect(jsonPath("$.groupPlanSlots").value(6))
                .andExpect(jsonPath("$.me.createGroup").value(true));
        send(post("/api/v1/group-watch"), host, "{\"name\":\"Friday\"}").andExpect(status().isOk());
        assertThat(entitlements.forUser(reload(host)).group().votingNight()).isTrue();
        jdbc.update("UPDATE users SET plan_unlock_ends_at = ? WHERE id = ?", now().minusMinutes(1), host.getId());
        assertThat(entitlements.forUser(reload(host)).group().votingNight()).isFalse();
    }

    @Test
    void aReachedLimitIsCountedAndSaysWhichPlansLiftIt() throws Exception {
        User u = user(Role.USER);
        for (int i = 0; i < 2; i++) {
            jdbc.update("INSERT INTO movies (imdb_id, title, year_val, type, genre) VALUES (?, 'Film', '2015', 'movie', 'Drama')", "ttint" + u.getId() + i);
        }
        send(post("/api/v1/favorites"), u, "{\"imdb_id\":\"ttint" + u.getId() + "0\"}").andExpect(status().is2xxSuccessful());
        for (int i = 0; i < 2; i++) {
            send(post("/api/v1/favorites"), u, "{\"imdb_id\":\"ttint" + u.getId() + "1\"}").andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("LIMIT_EXCEEDED")).andExpect(jsonPath("$.limit").value("FAVORITES"))
                    .andExpect(jsonPath("$.plans[0]").value("SOLO")).andExpect(jsonPath("$.plans[1]").value("DUO"));
        }
        assertThat(jdbc.queryForList("SELECT detail FROM usage_events WHERE user_id = ? AND kind = 'LIMIT'", String.class, u.getId()))
                .containsExactly("FAVORITES"); // once a day, however often they try
    }

    @Test
    void statisticsCountPeopleAndCouplesPerWeek() throws Exception {
        User admin = user(Role.ADMIN);
        User a = user(Role.USER);
        User b = user(Role.USER);
        User c = user(Role.USER);
        User d = user(Role.USER);
        link(a, b);
        link(c, d);
        LocalDate week = LocalDate.now(ZoneOffset.UTC).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        // Last week: both couples. This week: a and b (one couple, both opened the app), so one couple came back.
        active(a, b, week.minusDays(3));
        active(d, c, week.minusDays(7));
        active(b, a, week);
        for (int i = 0; i < 2; i++) {
            mvc.perform(auth(get("/api/v1/me/entitlements"), a)).andExpect(status().isOk());
        }
        event(a, week, "LIMIT", "AI_SEARCH", "");
        event(c, week, "LIMIT", "AI_SEARCH", "");
        send(post("/api/v1/plan-interest/view"), a, "{\"source\":\"AI_SEARCH\"}").andExpect(status().isNoContent());
        send(post("/api/v1/plan-interest/view"), a, "{}").andExpect(status().isNoContent());
        send(post("/api/v1/plan-interest/press"), a, "{\"plan\":\"DUO\",\"period\":\"MONTH\",\"source\":\"AI_SEARCH\"}");
        send(post("/api/v1/plan-interest/press"), a, "{\"plan\":\"SOLO\",\"period\":\"YEAR\",\"source\":\"AI_SEARCH\"}");
        send(post("/api/v1/plan-interest/press"), admin, "{\"plan\":\"GROUP\",\"period\":\"MONTH\"}");
        send(put("/api/v1/plan-interest/notify"), a, "{\"plan\":\"DUO\",\"on\":true}");
        send(put("/api/v1/plan-interest/answer"), a, "{\"plan\":\"DUO\",\"answer\":\"A shared diary\"}");
        send(post("/api/v1/plan-interest/unlock"), a, "{\"plan\":\"DUO\"}").andExpect(status().isOk());

        JsonNode all = report(admin, false);
        JsonNode now = all.at("/weeks/0");
        assertThat(all.get("weeks").size()).isEqualTo(2); // nothing before counting began
        assertThat(now.get("start").asText()).isEqualTo(week.toString());
        assertThat(now.get("activePeople").asInt()).isEqualTo(2);
        assertThat(now.get("couples").asInt()).isEqualTo(1);
        assertThat(now.get("returningCouples").asInt()).isEqualTo(1);
        assertThat(now.get("reachedLimit").asInt()).isEqualTo(2);
        assertThat(now.get("sawPrices").asInt()).isEqualTo(1);
        assertThat(now.get("pressed").asInt()).isEqualTo(2);
        assertThat(now.at("/presses/DUO:MONTH").asInt()).isEqualTo(1);
        assertThat(now.at("/presses/SOLO:YEAR").asInt()).isEqualTo(1);
        assertThat(now.at("/presses/GROUP:MONTH").asInt()).isEqualTo(1);
        assertThat(now.get("unlocked").asInt()).isEqualTo(1);
        assertThat(now.get("leftEmail").asInt()).isEqualTo(1);
        assertThat(now.get("newUsers").asInt()).isGreaterThanOrEqualTo(5);
        assertThat(all.at("/weeks/1/couples").asInt()).isEqualTo(2);
        assertThat(all.at("/weeks/1/returningCouples").asInt()).isZero();
        assertThat(all.at("/sources/0/source").asText()).isIn("AI_SEARCH", "");
        for (JsonNode s : all.get("sources")) {
            assertThat(s.get("pressed").asInt()).isEqualTo(1);
            assertThat(s.get("reached").isNull()).isEqualTo(s.get("source").asText().isEmpty());
        }
        assertThat(all.at("/answers/0/text").asText()).isEqualTo("A shared diary");
        assertThat(all.at("/emails/0/email").asText()).isEqualTo(a.getEmail());
        assertThat(all.at("/emails/0/plans/0").asText()).isEqualTo("DUO");

        JsonNode withoutMe = report(admin, true).at("/weeks/0");
        assertThat(withoutMe.get("pressed").asInt()).isEqualTo(1);
        assertThat(withoutMe.at("/presses/GROUP:MONTH").isMissingNode()).isTrue();
        mvc.perform(auth(get("/api/admin/statistics"), a)).andExpect(status().isForbidden());
    }

    @Test
    void oldEventsAreDeletedAfterTheKeepingTime() {
        User u = user(Role.USER);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        event(u, today.minusDays(UsageEvents.KEEP_DAYS + 1), "PRICES", "", "");
        event(u, today.minusDays(UsageEvents.KEEP_DAYS), "PRICES", "", "");
        new UsageEvents(jdbc).active(u);
        assertThat(jdbc.queryForList("SELECT day FROM usage_events WHERE user_id = ? ORDER BY day", LocalDate.class, u.getId()))
                .containsExactly(today.minusDays(UsageEvents.KEEP_DAYS), today);
    }

    // ---------------------------------------------------------------- helpers

    private void active(User u, User partner, LocalDate day) {
        jdbc.update("INSERT INTO usage_events (user_id, day, kind, partner_id) VALUES (?, ?, 'ACTIVE', ?) ON CONFLICT DO NOTHING",
                u.getId(), day, partner.getId());
    }

    private void event(User u, LocalDate day, String kind, String detail, String source) {
        jdbc.update("INSERT INTO usage_events (user_id, day, kind, detail, source) VALUES (?, ?, ?, ?, ?)", u.getId(), day, kind, detail, source);
    }

    private JsonNode report(User admin, boolean withoutMe) throws Exception {
        return json.readTree(mvc.perform(auth(get("/api/admin/statistics").param("withoutMe", "" + withoutMe), admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private ResultActions send(MockHttpServletRequestBuilder req, User u, String body) throws Exception {
        return mvc.perform(auth(req, u).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private User user(Role role) {
        int n = SEQ.incrementAndGet();
        return users.save(User.builder().email("interest_" + n + "@example.com").displayUsername("interest_" + n)
                .password("x").firstName("Sam").lastName("Tester").role(role).isVerified(true)
                .subscriptionPlan(SubscriptionPlan.FREE).build());
    }

    private void link(User a, User b) {
        jdbc.update("update users set partner_id = ? where id = ?", b.getId(), a.getId());
        jdbc.update("update users set partner_id = ? where id = ?", a.getId(), b.getId());
    }

    private User reload(User u) {
        return users.findById(u.getId()).orElseThrow();
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder req, User user) {
        return req.header("Authorization", "Bearer " + jwt.generateToken(reload(user)));
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}
