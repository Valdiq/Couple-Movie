package vladyslav.stasyshyn.couple_movie;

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
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.config.JwtService;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroup;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMember;
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.push.PushCategory;
import vladyslav.stasyshyn.couple_movie.push.PushNotifier;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMemberRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;
import vladyslav.stasyshyn.couple_movie.vote.GroupVoteService;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * F-11: group voting night. Only members see anything (404 otherwise); starting needs the host's Group plan; ballots
 * stay secret (no counts before the close, never anyone else's ranking); the last ballot or the deadline closes the
 * vote once with an instant-runoff result; pushes for start, reminder and result.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
@RecordApplicationEvents
class GroupVoteIntegrationTest {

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
    @MockBean
    private PushNotifier push;

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JwtService jwt;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private UserRepository users;
    @Autowired private WatchGroupRepository groups;
    @Autowired private WatchGroupMemberRepository members;
    @Autowired private GroupVoteService service;
    @Autowired private ApplicationEvents events;

    private static final AtomicInteger SEQ = new AtomicInteger();

    @BeforeEach
    void resetPush() {
        clearInvocations(push);
    }

    @Test
    void outsidersGet404AnonymousGets401AndAFreeGroupSeesALockedPreview() throws Exception {
        Setup s = setup(false);
        mvc.perform(get(s.base())).andExpect(status().isUnauthorized());
        mvc.perform(post(s.base()).contentType(MediaType.APPLICATION_JSON).content(s.startBody(null)))
                .andExpect(status().isUnauthorized());

        mvc.perform(get(s.base()).header("Authorization", token(s.c()))).andExpect(status().isOk())
                .andExpect(jsonPath("$.entitled").value(false)).andExpect(jsonPath("$.unlockPlan").value("GROUP"))
                .andExpect(jsonPath("$.open").doesNotExist());
        start(s, s.b(), null).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PLAN_REQUIRED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM group_votes WHERE group_id = ?", Integer.class,
                s.group().getId())).isZero();

        enableGroupPlan(s.host());
        mvc.perform(get(s.base()).header("Authorization", token(s.outsider()))).andExpect(status().isNotFound());
        start(s, s.outsider(), null).andExpect(status().isNotFound());
        long vote = id(start(s, s.b(), null).andExpect(status().isCreated()));
        for (var call : List.of(get("/api/v1/group-votes/" + vote),
                post("/api/v1/group-votes/" + vote + "/ballot").contentType(MediaType.APPLICATION_JSON)
                        .content(ballot(s.films().get(0))),
                post("/api/v1/group-votes/" + vote + "/cancel"))) {
            mvc.perform(call.header("Authorization", token(s.outsider()))).andExpect(status().isNotFound());
        }
        mvc.perform(get("/api/v1/group-votes/999999999").header("Authorization", token(s.b())))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/group-votes/abc").header("Authorization", token(s.b())))
                .andExpect(status().is4xxClientError());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM group_vote_ballots WHERE vote_id = ?", Integer.class,
                vote)).isZero();
    }

    @Test
    void startingValidatesTheFilmsAndTheDeadlineAndAllowsOneOpenVote() throws Exception {
        Setup s = setup(true);
        List<String> f = s.films();
        start(s, s.b(), "{\"candidates\":[" + c(f.get(0)) + "," + c(f.get(1)) + "]}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CANDIDATES"));
        start(s, s.b(), "{\"candidates\":[" + c(f.get(0)) + "," + c(f.get(0)) + "," + c(f.get(1)) + "]}")
                .andExpect(status().isBadRequest());
        List<String> nine = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            nine.add(c("tt55" + i));
        }
        start(s, s.b(), "{\"candidates\":[" + String.join(",", nine) + "]}").andExpect(status().isBadRequest());
        start(s, s.b(), "{\"candidates\":[" + c(f.get(0)) + "," + c(f.get(1)) + "," + c("tt0000001999") + "]}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("UNKNOWN_FILM"));
        start(s, s.b(), "{\"candidates\":[" + c(f.get(0)) + "," + c(f.get(1)) + ",{\"imdbId\":\"" + f.get(2)
                + "\",\"source\":\"HACK\"}]}").andExpect(status().isBadRequest());
        start(s, s.b(), s.startBody(10)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DEADLINE"));
        start(s, s.b(), s.startBody(48 * 60 + 1)).andExpect(status().isBadRequest());
        start(s, s.b(), "{\"candidates\":\"nope\"}").andExpect(status().is4xxClientError());
        start(s, s.b(), "not json").andExpect(status().is4xxClientError());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM group_votes WHERE group_id = ?", Integer.class,
                s.group().getId())).isZero();

        // Default deadline 2 h; the starter is told nothing, the others get "vote started".
        String body = start(s, s.b(), null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("OPEN")).andExpect(jsonPath("$.candidates.length()").value(3))
                .andExpect(jsonPath("$.candidates[0].source").value("LIST"))
                .andExpect(jsonPath("$.startedByMe").value(true)).andExpect(jsonPath("$.canCancel").value(true))
                .andReturn().getResponse().getContentAsString();
        JsonNode view = json.readTree(body);
        assertThat(java.time.Duration.between(java.time.LocalDateTime.parse(view.get("createdAt").asText()),
                java.time.LocalDateTime.parse(view.get("deadlineAt").asText())).toMinutes()).isEqualTo(120);
        verify(push).notify(eq(s.host().getId()), eq(PushCategory.GROUP_VOTE_STARTED), anyMap(), anyString(), anyString());
        verify(push).notify(eq(s.c().getId()), eq(PushCategory.GROUP_VOTE_STARTED), anyMap(), anyString(), anyString());
        verify(push, never()).notify(eq(s.b().getId()), eq(PushCategory.GROUP_VOTE_STARTED), anyMap(), anyString(), anyString());

        start(s, s.c(), s.startBody(48 * 60)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VOTE_OPEN"));
    }

    @Test
    void ballotsStaySecretUntilEveryoneVotedThenTheCountRevealsOnlyTotals() throws Exception {
        Setup s = setup(true);
        List<String> f = s.films();
        long vote = id(start(s, s.host(), null));

        castBallot(vote, s.host(), "{\"ranking\":[\"tt0000000001\"]}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_RANKING"));
        castBallot(vote, s.host(), "{\"ranking\":[]}").andExpect(status().isBadRequest());
        castBallot(vote, s.host(), "{\"ranking\":[\"" + f.get(0) + "\",\"" + f.get(0) + "\"]}")
                .andExpect(status().isBadRequest());
        castBallot(vote, s.host(), "{}").andExpect(status().isBadRequest());

        // Host: f2 > f0. Changing a ballot before the close is allowed.
        castBallot(vote, s.host(), ballot(f.get(1))).andExpect(status().isOk());
        castBallot(vote, s.host(), ballot(f.get(2), f.get(0))).andExpect(status().isOk())
                .andExpect(jsonPath("$.myRanking[0]").value(f.get(2)))
                .andExpect(jsonPath("$.status").value("OPEN")).andExpect(jsonPath("$.result").doesNotExist());

        // b sees that the host voted, but not how, and no counts at all.
        String seenByB = mvc.perform(get("/api/v1/group-votes/" + vote).header("Authorization", token(s.b())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.myRanking").isEmpty())
                .andExpect(jsonPath("$.result").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        JsonNode voters = json.readTree(seenByB).get("voters");
        assertThat(voters).hasSize(3);
        voters.forEach(v -> assertThat(v.get("voted").asBoolean()).isEqualTo(v.get("userId").asLong() == s.host().getId()));
        assertThat(seenByB).doesNotContain("tallies").doesNotContain("ranking\":[\"");
        mvc.perform(get(s.base()).header("Authorization", token(s.c()))).andExpect(jsonPath("$.open.id").value(vote))
                .andExpect(jsonPath("$.open.myRanking").isEmpty()).andExpect(jsonPath("$.open.result").doesNotExist());

        // b: f1 > f0, c: f0. Round 1: 1-1-1, f0 and f1 and f2 tie; nobody has a majority.
        castBallot(vote, s.b(), ballot(f.get(1), f.get(0))).andExpect(jsonPath("$.status").value("OPEN"));
        verify(push, never()).notify(anyLong(), eq(PushCategory.GROUP_VOTE_RESULT), anyMap(), anyString(), anyString());
        String done = castBallot(vote, s.c(), ballot(f.get(0))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED")).andExpect(jsonPath("$.outcome").value("ALL_VOTED"))
                .andExpect(jsonPath("$.result.ballots").value(3))
                .andReturn().getResponse().getContentAsString();
        JsonNode result = json.readTree(done).get("result");
        assertThat(result.get("rounds").get(0).get("tied")).hasSize(3);
        assertThat(result.get("winner").asText()).isIn(f);
        verify(push, times(3)).notify(anyLong(), eq(PushCategory.GROUP_VOTE_RESULT), anyMap(), anyString(), anyString());
        assertThat(events.stream(GroupVoteService.GroupVoteDecided.class)
                .filter(e -> e.voteId() == vote)).hasSize(1);

        // Everyone gets the same result, and only their own ballot.
        mvc.perform(get("/api/v1/group-votes/" + vote).header("Authorization", token(s.b())))
                .andExpect(jsonPath("$.result.winner").value(result.get("winner").asText()))
                .andExpect(jsonPath("$.myRanking[0]").value(f.get(1)))
                .andExpect(jsonPath("$.result.seed").isNumber());
        castBallot(vote, s.b(), ballot(f.get(2))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VOTE_CLOSED"));
        mvc.perform(get(s.base()).header("Authorization", token(s.c()))).andExpect(jsonPath("$.open").doesNotExist())
                .andExpect(jsonPath("$.recent[0].id").value(vote));
    }

    @Test
    void theDeadlineJobCountsWhatIsThereAndTheReminderGoesOnceToNonVoters() throws Exception {
        Setup s = setup(true);
        List<String> f = s.films();
        long vote = id(start(s, s.b(), s.startBody(60)));
        castBallot(vote, s.b(), ballot(f.get(1), f.get(2))).andExpect(status().isOk());
        clearInvocations(push);

        jdbc.update("UPDATE group_votes SET remind_at = now() - interval '1 minute' WHERE id = ?", vote);
        assertThat(service.nextDue()).as("the timer wakes for the reminder").hasValueSatisfying(t -> assertThat(t).isBefore(Instant.now()));
        service.runDueWork();
        service.runDueWork();
        assertThat(service.nextDue()).as("and rests once it is sent").hasValueSatisfying(t -> assertThat(t).isAfter(Instant.now()));
        verify(push).notify(eq(s.host().getId()), eq(PushCategory.GROUP_VOTE_REMINDER), anyMap(), anyString(), anyString());
        verify(push).notify(eq(s.c().getId()), eq(PushCategory.GROUP_VOTE_REMINDER), anyMap(), anyString(), anyString());
        verify(push, never()).notify(eq(s.b().getId()), eq(PushCategory.GROUP_VOTE_REMINDER), anyMap(), anyString(), anyString());

        jdbc.update("UPDATE group_votes SET deadline_at = now() - interval '1 minute' WHERE id = ?", vote);
        assertThat(service.nextDue()).as("the timer wakes for the deadline").hasValueSatisfying(t -> assertThat(t).isBefore(Instant.now()));
        service.runDueWork();
        service.runDueWork();
        assertThat(service.nextDue()).as("and rests once it is counted").matches(t -> t.isEmpty() || t.get().isAfter(Instant.now()));
        assertThat(jdbc.queryForObject("SELECT outcome FROM group_votes WHERE id = ?", String.class, vote))
                .isEqualTo("DEADLINE");
        assertThat(jdbc.queryForObject("SELECT winner_imdb_id FROM group_votes WHERE id = ?", String.class, vote))
                .isEqualTo(f.get(1));
        verify(push, times(3)).notify(anyLong(), eq(PushCategory.GROUP_VOTE_RESULT), anyMap(), anyString(), anyString());
        mvc.perform(get("/api/v1/group-votes/" + vote).header("Authorization", token(s.c())))
                .andExpect(jsonPath("$.result.winner").value(f.get(1)))
                .andExpect(jsonPath("$.result.rounds[0].winner").value(f.get(1)))
                .andExpect(jsonPath("$.candidates[0].tasteFit").isNumber());
        castBallot(vote, s.c(), ballot(f.get(0))).andExpect(status().isConflict());
    }

    @Test
    void aBallotAfterTheDeadlineIsRefusedButTheCountIsKept() throws Exception {
        Setup s = setup(true);
        long vote = id(start(s, s.b(), null));
        castBallot(vote, s.b(), ballot(s.films().get(2))).andExpect(status().isOk());
        jdbc.update("UPDATE group_votes SET deadline_at = now() - interval '1 minute' WHERE id = ?", vote);
        castBallot(vote, s.c(), ballot(s.films().get(0))).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT winner_imdb_id FROM group_votes WHERE id = ?", String.class, vote))
                .isEqualTo(s.films().get(2));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM group_vote_ballots WHERE vote_id = ?", Integer.class,
                vote)).isEqualTo(1);
    }

    @Test
    void onlyTheStarterOrTheHostCancelsAndThenANewVoteCanStart() throws Exception {
        Setup s = setup(true);
        long vote = id(start(s, s.b(), null));
        mvc.perform(post("/api/v1/group-votes/" + vote + "/cancel").header("Authorization", token(s.c())))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/group-votes/" + vote).header("Authorization", token(s.c())))
                .andExpect(jsonPath("$.canCancel").value(false));
        mvc.perform(post("/api/v1/group-votes/" + vote + "/cancel").header("Authorization", token(s.host())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.result").doesNotExist());
        mvc.perform(get(s.base()).header("Authorization", token(s.c()))).andExpect(jsonPath("$.open").doesNotExist())
                .andExpect(jsonPath("$.recent").isEmpty());
        start(s, s.c(), null).andExpect(status().isCreated());
        verify(push, never()).notify(anyLong(), eq(PushCategory.GROUP_VOTE_RESULT), anyMap(), anyString(), anyString());
    }

    @Test
    void aMemberWhoLeftNoLongerCountsAndTheOthersCloseTheVote() throws Exception {
        Setup s = setup(true);
        long vote = id(start(s, s.host(), null));
        castBallot(vote, s.c(), ballot(s.films().get(0))).andExpect(status().isOk());
        jdbc.update("DELETE FROM watch_group_members WHERE group_id = ? AND user_id = ?", s.group().getId(), s.c().getId());
        mvc.perform(get("/api/v1/group-votes/" + vote).header("Authorization", token(s.c())))
                .andExpect(status().isNotFound());
        castBallot(vote, s.host(), ballot(s.films().get(1))).andExpect(jsonPath("$.status").value("OPEN"));
        castBallot(vote, s.b(), ballot(s.films().get(1))).andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.result.ballots").value(2))
                .andExpect(jsonPath("$.result.winner").value(s.films().get(1)));
    }

    // ------------------------------------------------------------------ helpers

    private record Setup(User host, User b, User c, User outsider, WatchGroup group, List<String> films) {
        String base() {
            return "/api/v1/group-votes/groups/" + group.getId();
        }

        String startBody(Integer minutes) {
            return "{\"candidates\":[" + GroupVoteIntegrationTest.c(films.get(0)) + "," + GroupVoteIntegrationTest.c(films.get(1)) + ","
                    + "{\"imdbId\":\"" + films.get(2) + "\",\"source\":\"SEARCH\"}]"
                    + (minutes == null ? "" : ",\"deadlineMinutes\":" + minutes) + "}";
        }
    }

    private Setup setup(boolean groupPlan) {
        User host = user();
        User b = user();
        User c = user();
        User outsider = user();
        if (groupPlan) {
            enableGroupPlan(host);
        }
        WatchGroup group = groups.save(WatchGroup.builder().name("Friday").ownerId(host.getId())
                .groupKey(UUID.randomUUID().toString()).build());
        for (User u : List.of(host, b, c)) {
            members.save(WatchGroupMember.builder().groupId(group.getId()).userId(u.getId()).build());
        }
        List<String> films = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            String id = "tt8" + String.format("%07d", SEQ.incrementAndGet());
            jdbc.update("INSERT INTO movies (imdb_id, title, year_val, genre) VALUES (?, ?, '2001', 'Drama')", id,
                    "Vote Film " + id);
            films.add(id);
        }
        return new Setup(host, b, c, outsider, group, films);
    }

    private void enableGroupPlan(User host) {
        User fresh = users.findById(host.getId()).orElseThrow();
        fresh.setGroupPlanSlots(6);
        users.save(fresh);
    }

    private static String c(String imdbId) {
        return "{\"imdbId\":\"" + imdbId + "\",\"source\":\"LIST\"}";
    }

    private static String ballot(String... ids) {
        return "{\"ranking\":[\"" + String.join("\",\"", ids) + "\"]}";
    }

    private ResultActions start(Setup s, User who, String body) throws Exception {
        return mvc.perform(post(s.base()).header("Authorization", token(who)).contentType(MediaType.APPLICATION_JSON)
                .content(body == null ? s.startBody(null) : body));
    }

    private ResultActions castBallot(long vote, User who, String body) throws Exception {
        return mvc.perform(post("/api/v1/group-votes/" + vote + "/ballot").header("Authorization", token(who))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private long id(ResultActions created) throws Exception {
        return json.readTree(created.andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    private User user() {
        int n = SEQ.incrementAndGet();
        return users.save(User.builder().email("vote_" + n + "_" + UUID.randomUUID() + "@example.com")
                .displayUsername("vote_" + n + "_" + UUID.randomUUID().toString().substring(0, 6))
                .password("x").firstName("Voter").lastName("Tester").role(Role.USER).isVerified(true)
                .subscriptionPlan(SubscriptionPlan.FREE).build());
    }

    private String token(User u) {
        return "Bearer " + jwt.generateToken(users.findById(u.getId()).orElseThrow());
    }

    private static long anyLong() {
        return org.mockito.ArgumentMatchers.anyLong();
    }
}
