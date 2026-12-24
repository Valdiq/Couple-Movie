package vladyslav.stasyshyn.couple_movie;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.config.JwtService;
import vladyslav.stasyshyn.couple_movie.entity.CoupleMovie;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroup;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMember;
import vladyslav.stasyshyn.couple_movie.exception.SubscriptionLimitExceededException;
import vladyslav.stasyshyn.couple_movie.limits.EntitlementService;
import vladyslav.stasyshyn.couple_movie.limits.PaidPlan;
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.repository.CoupleMovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMemberRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;
import vladyslav.stasyshyn.couple_movie.service.WatchGroupService;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * IMP-14 (final plan P4.1, P4.2): plan tiers and entitlements. Free, Solo (upgrades Me), Duo (the host pays, both
 * partners and the shared Us space are upgraded) and Group (the host's group, slot based). Plans stack, and the
 * 7-day Duo trial runs once per account. Paid chat caps are lowered here so the tests stay small.
 */
@SpringBootTest(properties = {"app.plan-limits.solo.ai-chat-per-month=2", "app.plan-limits.duo.ai-chat-per-month=4"})
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class PlanEntitlementsIntegrationTest {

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
    @Autowired private MovieRepository movies;
    @Autowired private CoupleMovieRepository coupleMovies;
    @Autowired private WatchGroupRepository groups;
    @Autowired private WatchGroupMemberRepository members;
    @Autowired private WatchGroupService groupService;
    @Autowired private EntitlementService entitlements;

    private static final AtomicInteger SEQ = new AtomicInteger();

    /** P4.4: the public pricing page reads the configured limits, so it can never drift from what is enforced. */
    @Test
    void anyoneCanReadThePlanLimits() throws Exception {
        mvc.perform(get("/api/v1/plans"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.free.favorites").value(15))
                .andExpect(jsonPath("$.free.coupleList").value(15))
                .andExpect(jsonPath("$.free.aiSearchPerDay").value(3))
                .andExpect(jsonPath("$.free.aiChatPerWeek").value(3))
                .andExpect(jsonPath("$.solo.aiChatPerMonth").value(2))
                .andExpect(jsonPath("$.duo.aiChatPerMonth").value(4))
                .andExpect(jsonPath("$.group.aiChatPerMonth").value(1000))
                .andExpect(jsonPath("$.group.includedSlots").value(6))
                .andExpect(jsonPath("$.group.maxSlots").value(10))
                .andExpect(jsonPath("$.trialDays").value(7));
    }

    @Test
    void freeUsersGetTheFreeLimits() throws Exception {
        User free = user(SubscriptionPlan.FREE);
        mvc.perform(auth(get("/api/v1/me/entitlements"), free))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("FREE"))
                .andExpect(jsonPath("$.trialAvailable").value(true))
                .andExpect(jsonPath("$.me.upgraded").value(false))
                .andExpect(jsonPath("$.me.favorites").value(15))
                .andExpect(jsonPath("$.me.aiSearchPerDay").value(3))
                .andExpect(jsonPath("$.me.surpriseMePerDay").value(3))
                .andExpect(jsonPath("$.free.liveSwipeSessionsPerWeek").value(2))
                .andExpect(jsonPath("$.me.aiChat.limit").value(3))
                .andExpect(jsonPath("$.me.aiChat.period").value("WEEK"))
                .andExpect(jsonPath("$.me.createGroup").value(false))
                .andExpect(jsonPath("$.us").doesNotExist())
                .andExpect(jsonPath("$.group").doesNotExist());
        mvc.perform(get("/api/v1/me/entitlements")).andExpect(status().isUnauthorized());

        for (int i = 0; i < 3; i++) {
            entitlements.consumeAiSearch(free);
            entitlements.consumeSurpriseMe(free);
        }
        assertThatThrownBy(() -> entitlements.consumeAiSearch(free)).isInstanceOf(SubscriptionLimitExceededException.class);
        assertThatThrownBy(() -> entitlements.consumeSurpriseMe(free)).isInstanceOf(SubscriptionLimitExceededException.class);
    }

    @Test
    void duoLiftsLiveSwipeForTheCoupleOnlyAndTheGroupPlanForItsGroupOnly() {
        User duo = user(SubscriptionPlan.DUO);
        User partner = user(SubscriptionPlan.FREE);
        link(duo, partner);
        User host = user(SubscriptionPlan.FREE);
        WatchGroup group = groupOwnedBy(host);

        for (User u : List.of(reload(duo), reload(partner))) {
            EntitlementService.LiveSwipePlan couple = entitlements.liveSwipePlan(u, null, 100);
            assertThat(couple.sessionsPerWeek()).isNull();
            assertThat(couple.cards()).isEqualTo(100);
            assertThat(couple.filters()).isTrue();
            assertThat(entitlements.coupleWrapped(u)).isTrue();
        }
        EntitlementService.LiveSwipePlan inGroup = entitlements.liveSwipePlan(reload(duo), group, 100);
        assertThat(inGroup.sessionsPerWeek()).isEqualTo(2);
        assertThat(inGroup.cards()).isEqualTo(30);
        entitlements.consumeLiveSwipeSession(duo, inGroup);
        entitlements.consumeLiveSwipeSession(duo, inGroup);
        assertThatThrownBy(() -> entitlements.consumeLiveSwipeSession(duo, inGroup))
                .isInstanceOfSatisfying(SubscriptionLimitExceededException.class,
                        x -> assertThat(x.getProperties().get("plans")).isEqualTo(List.of(PaidPlan.GROUP)));

        host.setGroupPlanSlots(6);
        users.save(host);
        assertThat(entitlements.liveSwipePlan(reload(partner), group, 100).sessionsPerWeek()).isNull();
        assertThat(entitlements.liveSwipePlan(reload(host), null, 100).sessionsPerWeek()).isEqualTo(2);
    }

    @Test
    void soloUpgradesOnlyThePayersMeSpace() throws Exception {
        User solo = user(SubscriptionPlan.SOLO);
        User partner = user(SubscriptionPlan.FREE);
        link(solo, partner);

        JsonNode e = entitlementsOf(solo);
        assertThat(e.at("/me/upgraded").asBoolean()).isTrue();
        assertThat(e.at("/me/favorites").isNull()).isTrue();
        assertThat(e.at("/me/aiChat/limit").asInt()).isEqualTo(2);
        assertThat(e.at("/me/aiChat/period").asText()).isEqualTo("MONTH");
        assertThat(e.at("/us/upgraded").asBoolean()).isFalse();
        assertThat(e.at("/us/sharedList").asInt()).isEqualTo(15);
        assertThat(entitlementsOf(partner).at("/me/favorites").asInt()).isEqualTo(15);

        // Unlimited AI search and Surprise Me, never counted.
        for (int i = 0; i < 5; i++) {
            entitlements.consumeAiSearch(reload(solo));
            entitlements.consumeSurpriseMe(reload(solo));
        }
        assertThat(reload(solo).getAiSearchPromptsToday()).isZero();

        // Nothing opens on the couple page or in a group: surprises for two and live swipe keep the free limits.
        for (int i = 0; i < 3; i++) {
            entitlements.consumeCoupleSurprise(reload(solo));
        }
        assertThatThrownBy(() -> entitlements.consumeCoupleSurprise(reload(solo)))
                .isInstanceOfSatisfying(SubscriptionLimitExceededException.class,
                        x -> assertThat(x.getProperties().get("plans")).isEqualTo(List.of(PaidPlan.DUO)));
        assertThat(entitlements.coupleWrapped(reload(solo))).isFalse();
        assertThat(entitlements.personalWrapped(reload(solo))).isTrue();
        EntitlementService.LiveSwipePlan swipe = entitlements.liveSwipePlan(reload(solo), null, 100);
        assertThat(swipe.sessionsPerWeek()).isEqualTo(2);
        assertThat(swipe.cards()).isEqualTo(30);
        assertThat(swipe.filters()).isFalse();

        // The shared list stays on the free limit: Solo does not upgrade Us.
        fillSharedList(solo, partner, 15);
        addToSharedList(solo).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("LIMIT_EXCEEDED"));

        // 2 chat messages a month (lowered in this test), and a failed answer gives one back.
        EntitlementService.AiChatCharge first = entitlements.chargeAiChat(reload(solo));
        entitlements.chargeAiChat(reload(solo));
        assertThatThrownBy(() -> entitlements.chargeAiChat(reload(solo))).isInstanceOf(SubscriptionLimitExceededException.class);
        entitlements.refundAiChat(first);
        entitlements.chargeAiChat(reload(solo));
        assertThat(reload(solo).getAiChatMessagesThisWeek()).isZero();
    }

    @Test
    void duoCoversBothPartnersAndUsUntilTheyUnlink() throws Exception {
        User host = user(SubscriptionPlan.DUO);
        User partner = user(SubscriptionPlan.FREE);
        link(host, partner);

        JsonNode covered = entitlementsOf(partner);
        assertThat(covered.at("/plan").asText()).isEqualTo("FREE");
        assertThat(covered.at("/coveredByPartnerDuo").asBoolean()).isTrue();
        assertThat(covered.at("/me/upgraded").asBoolean()).isTrue();
        assertThat(covered.at("/me/favorites").isNull()).isTrue();
        assertThat(covered.at("/me/aiChat/sharedWithPartner").asBoolean()).isTrue();
        assertThat(covered.at("/us/upgraded").asBoolean()).isTrue();
        assertThat(covered.at("/us/sharedList").isNull()).isTrue();
        assertThat(covered.at("/us/coupleAiChat").asBoolean()).isTrue();
        assertThat(covered.at("/trialAvailable").asBoolean()).isFalse();

        // Unlimited shared list for both, whoever adds.
        fillSharedList(host, partner, 15);
        addToSharedList(partner).andExpect(status().isOk());

        // One chat pool of 4 (lowered in this test) for the couple, counted on the payer's row.
        entitlements.chargeAiChat(reload(host));
        entitlements.chargeAiChat(reload(partner));
        entitlements.chargeAiChat(reload(partner));
        entitlements.chargeAiChat(reload(host));
        assertThatThrownBy(() -> entitlements.chargeAiChat(reload(partner))).isInstanceOf(SubscriptionLimitExceededException.class);
        assertThat(reload(host).getAiChatMessagesThisMonth()).isEqualTo(4);
        assertThat(reload(partner).getAiChatMessagesThisMonth()).isZero();

        // Unlinking ends the coverage at once.
        mvc.perform(auth(post("/api/v1/couple/break"), partner)).andExpect(status().isOk());
        JsonNode after = entitlementsOf(partner);
        assertThat(after.at("/coveredByPartnerDuo").asBoolean()).isFalse();
        assertThat(after.at("/me/upgraded").asBoolean()).isFalse();
        assertThat(after.at("/me/favorites").asInt()).isEqualTo(15);
        assertThat(after.at("/me/aiChat/period").asText()).isEqualTo("WEEK");
        assertThat(after.has("us") && !after.get("us").isNull()).isFalse();
        assertThat(entitlementsOf(host).at("/me/upgraded").asBoolean()).isTrue();
    }

    @Test
    void theDuoTrialRunsSevenDaysOncePerAccount() throws Exception {
        User user = user(SubscriptionPlan.FREE);
        User partner = user(SubscriptionPlan.FREE);
        link(user, partner);

        String body = mvc.perform(auth(post("/api/v1/me/trial"), user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("DUO"))
                .andExpect(jsonPath("$.trialActive").value(true))
                .andExpect(jsonPath("$.trialAvailable").value(false))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).contains("trialEndsAt");
        LocalDateTime ends = reload(user).getDuoTrialEndsAt();
        assertThat(ends).isBetween(now().plusDays(7).minusMinutes(5), now().plusDays(7).plusMinutes(5));
        // The trial is a Duo: the partner is covered too.
        assertThat(entitlementsOf(partner).at("/coveredByPartnerDuo").asBoolean()).isTrue();

        mvc.perform(auth(post("/api/v1/me/trial"), user)).andExpect(status().isConflict());

        // After 7 days both are back on Free, and the trial cannot start again.
        jdbc.update("update users set duo_trial_ends_at = ? where id = ?", now().minusMinutes(1), user.getId());
        JsonNode expired = entitlementsOf(user);
        assertThat(expired.at("/plan").asText()).isEqualTo("FREE");
        assertThat(expired.at("/trialActive").asBoolean()).isFalse();
        assertThat(expired.at("/trialAvailable").asBoolean()).isFalse();
        assertThat(entitlementsOf(partner).at("/coveredByPartnerDuo").asBoolean()).isFalse();
        mvc.perform(auth(post("/api/v1/me/trial"), user)).andExpect(status().isConflict());

        // A saved stale copy of the user does not clear the used trial.
        User stale = reload(user);
        stale.setDuoTrialEndsAt(null);
        stale.setFirstName("Renamed");
        users.save(stale);
        assertThat(reload(user).getDuoTrialEndsAt()).isNotNull();

        // Paying Duo users have nothing to try.
        mvc.perform(auth(post("/api/v1/me/trial"), user(SubscriptionPlan.DUO))).andExpect(status().isConflict());
        // A Solo user can try Duo, and keeps Solo afterwards.
        User solo = user(SubscriptionPlan.SOLO);
        mvc.perform(auth(post("/api/v1/me/trial"), solo)).andExpect(status().isOk()).andExpect(jsonPath("$.plan").value("DUO"));
        jdbc.update("update users set duo_trial_ends_at = ? where id = ?", now().minusMinutes(1), solo.getId());
        assertThat(entitlementsOf(solo).at("/plan").asText()).isEqualTo("SOLO");
    }

    @Test
    void groupsAreFreeToJoinAndOnlyGroupPlanHostsCreateThem() throws Exception {
        User free = user(SubscriptionPlan.FREE);
        mvc.perform(auth(post("/api/v1/group-watch"), free).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Nope\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("LIMIT_EXCEEDED"));

        User host = groupHost(8);
        assertThat(entitlementsOf(host).at("/me/createGroup").asBoolean()).isTrue();
        String key = groupService.createGroup(reload(host), "Friday club").getGroupKey();
        groupService.joinGroup(reload(free), key);
        Long requestId = jdbc.queryForObject("select id from watch_group_requests where user_id = ?", Long.class, free.getId());
        groupService.acceptRequest(reload(host), requestId);

        JsonNode g = entitlementsOf(free).get("group");
        assertThat(g.get("upgraded").asBoolean()).isTrue();
        assertThat(g.get("host").asBoolean()).isFalse();
        assertThat(g.get("slots").asInt()).isEqualTo(8);
        assertThat(g.get("maxMembers").asInt()).isEqualTo(8);
        assertThat(g.get("groupAiChat").asBoolean()).isTrue();
        assertThat(g.get("groupAiChatPerMonth").asInt()).isEqualTo(1000);
        // The group upgrades the group space only, not the member's own Me space.
        assertThat(entitlementsOf(free).at("/me/upgraded").asBoolean()).isFalse();
    }

    @Test
    void groupSizeFollowsPaidSlotsBetweenSixAndTenAndLegacyGroupsGetSix() {
        assertThat(entitlements.groupMaxMembers(groupOwnedBy(groupHost(6)))).isEqualTo(6);
        assertThat(entitlements.groupMaxMembers(groupOwnedBy(groupHost(9)))).isEqualTo(9);
        assertThat(entitlements.groupMaxMembers(groupOwnedBy(groupHost(25)))).isEqualTo(10);
        assertThat(entitlements.groupMaxMembers(groupOwnedBy(groupHost(2)))).isEqualTo(6);
        // A group created before plans (its host has no Group plan) gets the Group plan default of 6 (owner, 2026-12-22).
        assertThat(entitlements.groupMaxMembers(groupOwnedBy(user(SubscriptionPlan.SOLO)))).isEqualTo(6);
    }

    @Test
    void plansStackAsAUnionOfOwnPlanPartnersDuoAndTheGroup() throws Exception {
        // A Group host who also pays Duo with a partner: Me and Us from Duo, the group from the Group plan.
        User host = groupHost(6);
        jdbc.update("update users set subscription_plan = 'DUO' where id = ?", host.getId());
        User partner = user(SubscriptionPlan.SOLO);
        link(host, partner);
        groupService.createGroup(reload(host), "Stacked");
        Long groupId = members.findByUserId(host.getId()).get(0).getGroupId();
        members.save(WatchGroupMember.builder().groupId(groupId).userId(partner.getId()).build());

        JsonNode h = entitlementsOf(host);
        assertThat(h.at("/plan").asText()).isEqualTo("DUO");
        assertThat(h.at("/groupPlanSlots").asInt()).isEqualTo(6);
        assertThat(h.at("/us/upgraded").asBoolean()).isTrue();
        assertThat(h.at("/group/upgraded").asBoolean()).isTrue();
        assertThat(h.at("/group/host").asBoolean()).isTrue();

        // A Solo partner covered by Duo: the better chat allowance (the couple's Duo pool) wins.
        JsonNode p = entitlementsOf(partner);
        assertThat(p.at("/plan").asText()).isEqualTo("SOLO");
        assertThat(p.at("/coveredByPartnerDuo").asBoolean()).isTrue();
        assertThat(p.at("/me/aiChat/limit").asInt()).isEqualTo(4);
        assertThat(p.at("/us/upgraded").asBoolean()).isTrue();
        assertThat(p.at("/group/upgraded").asBoolean()).isTrue();
        assertThat(p.at("/me/createGroup").asBoolean()).isFalse();
    }

    // ---------------------------------------------------------------- helpers

    private User user(SubscriptionPlan plan) {
        int n = SEQ.incrementAndGet();
        return users.save(User.builder().email("plan_" + n + "@example.com").displayUsername("plan_user_" + n)
                .password("x").firstName("Plan").lastName("Tester").role(Role.USER).isVerified(true)
                .subscriptionPlan(plan).build());
    }

    private User groupHost(int slots) {
        User u = user(SubscriptionPlan.FREE);
        u.setGroupPlanSlots(slots);
        return users.save(u);
    }

    private WatchGroup groupOwnedBy(User owner) {
        return groups.save(WatchGroup.builder().name("G").ownerId(owner.getId()).groupKey(UUID.randomUUID().toString()).build());
    }

    private void link(User a, User b) {
        jdbc.update("update users set partner_id = ? where id = ?", b.getId(), a.getId());
        jdbc.update("update users set partner_id = ? where id = ?", a.getId(), b.getId());
    }

    private User reload(User u) {
        return users.findById(u.getId()).orElseThrow();
    }

    private void fillSharedList(User a, User b, int count) {
        String key = CoupleMovie.buildCoupleKey(a.getId(), b.getId());
        for (int i = 0; i < count; i++) {
            coupleMovies.save(CoupleMovie.builder().coupleKey(key).imdbId("ttfill" + a.getId() + "x" + i).title("F" + i)
                    .addedByUserId(a.getId()).userYouAdded(true).build());
        }
    }

    private org.springframework.test.web.servlet.ResultActions addToSharedList(User u) throws Exception {
        String id = "ttnew" + u.getId();
        movies.save(Movie.builder().imdbId(id).title("New").year("2020").type("movie").build());
        return mvc.perform(auth(post("/api/v1/couple/movies"), u).contentType(MediaType.APPLICATION_JSON)
                .content("{\"imdb_id\":\"" + id + "\"}"));
    }

    private JsonNode entitlementsOf(User u) throws Exception {
        return json.readTree(mvc.perform(auth(get("/api/v1/me/entitlements"), u)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder req, User user) {
        return req.header("Authorization", "Bearer " + jwt.generateToken(reload(user)));
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}
