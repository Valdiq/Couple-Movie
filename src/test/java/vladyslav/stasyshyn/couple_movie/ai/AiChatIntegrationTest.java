package vladyslav.stasyshyn.couple_movie.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.ToolCall;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmException;
import vladyslav.stasyshyn.couple_movie.ai.store.AiPendingActionRepository;
import vladyslav.stasyshyn.couple_movie.config.JwtService;
import vladyslav.stasyshyn.couple_movie.entity.CoupleMovie;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroup;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMember;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMovie;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMovieRating;
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.repository.CoupleMovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserFavoriteRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMemberRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMovieRatingRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * IMP-16: AI chat v2 end to end on Postgres, with the deterministic fake model in place of Vertex AI:
 * streaming, chat memory, ownership, quotas, the daily spend cap, model failures and confirmed actions.
 */
@SpringBootTest(properties = "app.ai.chat.daily-token-budget=5000000")
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class AiChatIntegrationTest {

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

    @TestConfiguration
    static class FakeModel {
        @Bean
        ScriptedLlm scriptedLlm() {
            return new ScriptedLlm(4);
        }
    }

    @MockBean
    private OmdbService omdbService;
    @MockBean
    private EmailService emailService;

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private ScriptedLlm llm;
    @Autowired private JwtService jwt;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private CatalogueChatTools tools;
    @Autowired private UserRepository users;
    @Autowired private MovieRepository movies;
    @Autowired private UserFavoriteRepository favorites;
    @Autowired private CoupleMovieRepository coupleMovies;
    @Autowired private WatchGroupRepository groups;
    @Autowired private WatchGroupMemberRepository members;
    @Autowired private WatchGroupMovieRepository groupMovies;
    @Autowired private WatchGroupMovieRatingRepository groupRatings;
    @Autowired private AiPendingActionRepository actions;

    private static final AtomicInteger SEQ = new AtomicInteger();
    private static final String MATRIX = "tt0133093";

    @BeforeEach
    void setUp() {
        llm.reset();
        jdbc.update("delete from ai_daily_spend");
        jdbc.update("delete from ai_usage");
        if (!movies.existsById(MATRIX)) {
            movies.save(Movie.builder().imdbId(MATRIX).title("The Matrix").year("1999").type("movie")
                    .genre("Action, Sci-Fi").plot("A hacker learns the truth about reality.").imdbRating(8.7)
                    .poster("https://img.example/matrix.jpg").build());
        }
    }

    @Test
    void streamsAnAnswerWithCardsAndRemembersTheConversation() throws Exception {
        User user = user("Zoryana", SubscriptionPlan.SOLO);
        llm.text("FILMS")
                .calls(new ToolCall("1", ChatTools.SEARCH, "{\"query\":\"matrix\"}"))
                .text("[PERSON_1], watch [The Matrix](movie://" + MATRIX + ") or [Nope](movie://tt7777777).");

        String body = stream(user, Map.of("message", "Zoryana here, something like The Matrix?"));
        List<JsonNode> events = events(body);
        assertThat(events).extracting(e -> e.get("event").asText()).contains("meta", "token", "card", "done")
                .doesNotContain("error");
        String conversationId = events.get(0).get("data").get("conversationId").asText();
        String answer = events.stream().filter(e -> e.get("event").asText().equals("token"))
                .map(e -> e.get("data").get("text").asText()).collect(Collectors.joining());
        assertThat(answer).isEqualTo("Zoryana, watch [The Matrix](movie://" + MATRIX + ") or Nope.");
        assertThat(events.stream().filter(e -> e.get("event").asText().equals("card")))
                .singleElement().satisfies(e -> assertThat(e.get("data").get("imdbId").asText()).isEqualTo(MATRIX));
        // The search tool ran against the real catalogue and the name never reached the model.
        assertThat(llm.requests()).hasSize(3);
        String sent = llm.requests().stream().map(AiChatEvalTest::flatten).collect(Collectors.joining());
        assertThat(sent).contains(MATRIX).doesNotContain("Zoryana").doesNotContain(user.getEmail());

        // Second message in the same conversation: the first exchange is sent as history.
        llm.reset();
        llm.text("FILMS").text("It is from 1999.");
        events(stream(user, Map.of("message", "How old is it?", "conversationId", conversationId)));
        assertThat(AiChatEvalTest.flatten(llm.requests().get(1))).contains("[PERSON_1], watch [The Matrix]");

        mvc.perform(auth(get("/api/v1/ai/chat/conversations/" + conversationId), user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(4))
                .andExpect(jsonPath("$.messages[1].content").value(answer))
                .andExpect(jsonPath("$.messages[1].cards[0].imdbId").value(MATRIX))
                .andExpect(jsonPath("$.messages[3].content").value("It is from 1999."));
        mvc.perform(auth(get("/api/v1/ai/chat/conversations"), user))
                .andExpect(jsonPath("$[0].id").value(conversationId))
                .andExpect(jsonPath("$[0].title").value("Zoryana here, something like The Matrix?"));
    }

    /** P5.2: the interface language (Accept-Language) reaches the prompt, and fixed replies are translated. */
    @Test
    void theChatRepliesInTheInterfaceLanguage() throws Exception {
        User user = user("Lang", SubscriptionPlan.SOLO);
        llm.text("FILMS").text("Polecam [The Matrix](movie://" + MATRIX + ").");
        events(stream(user, Map.of("message", "coś jak Matrix?"), "pl-PL,pl;q=0.9,en;q=0.8"));
        assertThat(llm.requests().get(1).system()).contains("Write your reply in Polish");

        llm.reset();
        llm.text("OFFTOPIC");
        String answer = events(stream(user, Map.of("message", "solve my homework"), "uk")).stream()
                .filter(e -> e.get("event").asText().equals("token"))
                .map(e -> e.get("data").get("text").asText()).collect(Collectors.joining());
        assertThat(answer).isEqualTo(ReplyLanguage.of(java.util.Locale.forLanguageTag("uk")).offTopic());

        llm.reset();
        llm.text("FILMS").text("Try The Matrix.");
        events(stream(user, Map.of("message", "films"), "xx"));
        assertThat(llm.requests().get(1).system()).contains("Write your reply in English");
    }

    @Test
    void conversationsBelongToTheirOwner() throws Exception {
        User owner = user("Owner", SubscriptionPlan.SOLO);
        User other = user("Other", SubscriptionPlan.SOLO);
        String id = events(stream(owner, Map.of("message", "hello"))).get(0).get("data").get("conversationId").asText();

        mvc.perform(auth(get("/api/v1/ai/chat/conversations/" + id), other)).andExpect(status().isNotFound());
        mvc.perform(auth(delete("/api/v1/ai/chat/conversations/" + id), other)).andExpect(status().isNotFound());
        mvc.perform(auth(post("/api/v1/ai/chat/stream"), other).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("message", "hi", "conversationId", id)))).andExpect(status().isNotFound());
        mvc.perform(auth(get("/api/v1/ai/chat/conversations/not-a-uuid"), owner)).andExpect(status().isNotFound());
        mvc.perform(auth(get("/api/v1/ai/chat/conversations"), other)).andExpect(jsonPath("$.length()").value(0));

        mvc.perform(auth(delete("/api/v1/ai/chat/conversations/" + id), owner)).andExpect(status().isNoContent());
        mvc.perform(auth(get("/api/v1/ai/chat/conversations/" + id), owner)).andExpect(status().isNotFound());
    }

    @Test
    void freeUsersGetThreeMessagesAWeekAndFailuresAreGivenBack() throws Exception {
        User free = user("Free", SubscriptionPlan.FREE);
        // R-24: a failing router falls back to the answer model, so both calls fail here.
        llm.fail().fail();
        List<JsonNode> failed = events(stream(free, Map.of("message", "films please")));
        assertThat(failed.get(failed.size() - 1).get("event").asText()).isEqualTo("error");
        assertThat(failed.get(failed.size() - 1).get("data").get("message").asText()).isEqualTo(AiChatService.AI_FAILED);
        assertThat(failed.get(failed.size() - 1).get("data").get("code").asText()).isEqualTo("AI_FAILED");

        for (int i = 0; i < 3; i++) {
            events(stream(free, Map.of("message", "films please")));
        }
        mvc.perform(auth(post("/api/v1/ai/chat/stream"), free).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"one more\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("LIMIT_EXCEEDED"));
    }

    /** R-24: a busy model gets one retry, then a plain reason; the unanswered question leaves the memory. */
    @Test
    void aBusyModelSaysSoAndForgetsTheUnansweredQuestion() throws Exception {
        User user = user("Busy", SubscriptionPlan.SOLO);
        LlmException busy = new LlmException(LlmException.Kind.BUSY, "RESOURCE_EXHAUSTED", null);
        llm.text("FILMS").fail(busy).fail(busy);
        List<JsonNode> events = events(stream(user, Map.of("message", "films please")));
        JsonNode last = events.get(events.size() - 1);
        assertThat(last.get("event").asText()).isEqualTo("error");
        assertThat(last.get("data").get("code").asText()).isEqualTo("AI_BUSY");
        assertThat(last.get("data").get("message").asText()).isEqualTo(AiChatService.AI_BUSY);
        String conversationId = events.get(0).get("data").get("conversationId").asText();
        mvc.perform(auth(get("/api/v1/ai/chat/conversations/" + conversationId), user))
                .andExpect(jsonPath("$.messages.length()").value(0));

        // The retry continues the same conversation with a single copy of the question.
        llm.text("FILMS").text("Try a comedy.");
        events(stream(user, Map.of("message", "films please", "conversationId", conversationId)));
        mvc.perform(auth(get("/api/v1/ai/chat/conversations/" + conversationId), user))
                .andExpect(jsonPath("$.messages.length()").value(2))
                .andExpect(jsonPath("$.messages[1].content").value("Try a comedy."));
    }

    /**
     * Regression for a flaky CI failure (ConcurrentModificationException in MockMvc's header printing): the worker
     * used to send the first event, and so write the response headers, while the request thread still read them.
     * A failing model answers instantly, which makes that window as wide as it gets; many turns catch the race.
     */
    @Test
    void instantAnswersNeverRaceTheRequestThreadOnResponseHeaders() throws Exception {
        User user = user("Racer", SubscriptionPlan.SOLO);
        for (int i = 0; i < 1500; i++) {
            llm.fail().fail();
            List<JsonNode> events = events(stream(user, Map.of("message", "films please")));
            assertThat(events).extracting(e -> e.get("event").asText()).containsExactly("meta", "error");
        }
    }

    @Test
    void theDailySpendCapStopsChatForEveryone() throws Exception {
        User user = user("Spender", SubscriptionPlan.FREE);
        jdbc.update("insert into ai_daily_spend (day, tokens) values (?, ?)", LocalDate.now(ZoneOffset.UTC), 5_000_000);
        mvc.perform(auth(post("/api/v1/ai/chat/stream"), user).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"films\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value(vladyslav.stasyshyn.couple_movie.exception.AiBudgetExceededException.MESSAGE))
                .andExpect(jsonPath("$.code").value("AI_BUDGET_EXCEEDED"));
        assertThat(users.findById(user.getId()).orElseThrow().getAiChatMessagesThisWeek()).isZero();
        assertThat(llm.requests()).isEmpty();
    }

    @Test
    void spendIsRecordedAndARunningOutBudgetEndsTheStreamPolitely() throws Exception {
        User user = user("Budget", SubscriptionPlan.SOLO);
        events(stream(user, Map.of("message", "films")));
        long used = jdbc.queryForObject("select tokens from ai_daily_spend", Long.class);
        assertThat(used).isPositive();
        // The per-model use behind the admin System page adds up to the same total.
        assertThat(jdbc.queryForObject("select sum(input_tokens + output_tokens) from ai_usage", Long.class)).isEqualTo(used);
        assertThat(jdbc.queryForList("select model from ai_usage", String.class)).doesNotContainNull().isNotEmpty();

        // The router call pushes the day over the budget; the answer call is then refused mid-stream.
        llm.reset();
        jdbc.update("update ai_daily_spend set tokens = ?", 5_000_000 - 1);
        List<JsonNode> events = events(stream(user, Map.of("message", "films")));
        assertThat(events.get(events.size() - 1).get("data").get("message").asText())
                .isEqualTo(vladyslav.stasyshyn.couple_movie.exception.AiBudgetExceededException.MESSAGE);
        assertThat(llm.requests()).hasSize(1);
    }

    @Test
    void theOwnerCanSwitchTheChatOffAndOn() throws Exception {
        User admin = user("Owner", SubscriptionPlan.FREE);
        jdbc.update("update users set role = 'ADMIN' where id = ?", admin.getId());
        User user = user("Reader", SubscriptionPlan.FREE);
        String path = "/api/admin/safety/ai-chat";
        mvc.perform(auth(get(path), admin)).andExpect(jsonPath("$.on").value(true));
        try {
            mvc.perform(auth(put(path), admin).contentType(MediaType.APPLICATION_JSON).content("{\"on\":false}"))
                    .andExpect(status().isOk());
            mvc.perform(auth(get(path), admin)).andExpect(jsonPath("$.on").value(false));
            mvc.perform(auth(post("/api/v1/ai/chat/stream"), user).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"message\":\"films\"}"))
                    .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"));
            assertThat(llm.requests()).isEmpty();
            assertThat(users.findById(user.getId()).orElseThrow().getAiChatMessagesThisWeek()).isZero();
        } finally {
            mvc.perform(auth(put(path), admin).contentType(MediaType.APPLICATION_JSON).content("{\"on\":true}"))
                    .andExpect(status().isOk());
        }
        assertThat(events(stream(user, Map.of("message", "films")))).isNotEmpty();
        mvc.perform(auth(put(path), admin).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theSystemPagePricesTodaysAiUseForAdminsOnly() throws Exception {
        User admin = user("Owner", SubscriptionPlan.FREE);
        jdbc.update("update users set role = 'ADMIN' where id = ?", admin.getId());
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        jdbc.update("insert into ai_usage values (?, 'gemini-3.5-flash', 3, 1000000, 100000), (?, 'no-price', 1, 10, 10)", today, today);
        jdbc.update("insert into ai_daily_spend (day, tokens) values (?, 1100020)", today);

        mvc.perform(auth(get("/api/admin/system"), user("Guest", SubscriptionPlan.DUO))).andExpect(status().isForbidden());
        mvc.perform(auth(get("/api/admin/system?range=YEAR"), admin)).andExpect(status().isBadRequest());
        mvc.perform(auth(get("/api/admin/system"), admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ai.state").value("OK"))
                .andExpect(jsonPath("$.ai.data.tokensToday").value(1100020))
                .andExpect(jsonPath("$.ai.data.today[0].model").value("gemini-3.5-flash"))
                // 1M in at $1.65 + 0.1M out at $9.90
                .andExpect(jsonPath("$.ai.data.today[0].usd").value(2.64))
                .andExpect(jsonPath("$.ai.data.today[1].usd").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.ai.data.days.length()").value(30))
                .andExpect(jsonPath("$.costs.state").value("OFF"))
                .andExpect(jsonPath("$.uptime.state").value("OFF"));
    }

    @Test
    void badInputIsRejectedBeforeAnyModelCall() throws Exception {
        User user = user("Input", SubscriptionPlan.FREE);
        for (String body : List.of("{}", "{\"message\":\"   \"}", "{\"message\":\"" + "x".repeat(1001) + "\"}", "not json")) {
            mvc.perform(auth(post("/api/v1/ai/chat/stream"), user).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/v1/ai/chat/stream").contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"hi\"}"))
                .andExpect(status().isUnauthorized());
        assertThat(llm.requests()).isEmpty();
        assertThat(users.findById(user.getId()).orElseThrow().getAiChatMessagesThisWeek()).isZero();
    }

    @Test
    void addingToAListNeedsTheOwnersConfirmationOnce() throws Exception {
        User user = user("Adder", SubscriptionPlan.SOLO);
        User other = user("Stranger", SubscriptionPlan.SOLO);
        llm.text("FILMS")
                .calls(new ToolCall("1", ChatTools.PROPOSE_ADD, "{\"imdb_id\":\"" + MATRIX + "\",\"list\":\"favorites\"}"))
                .text("Press Confirm to add it.");
        List<JsonNode> events = events(stream(user, Map.of("message", "add The Matrix to my favourites")));
        JsonNode action = events.stream().filter(e -> e.get("event").asText().equals("action")).findFirst().orElseThrow().get("data");
        assertThat(action.get("list").asText()).isEqualTo("favorites");
        assertThat(favorites.existsByUserAndImdbId(user, MATRIX)).isFalse();

        String confirm = "/api/v1/ai/chat/actions/" + action.get("id").asText() + "/confirm";
        mvc.perform(auth(post(confirm), other)).andExpect(status().isNotFound());
        mvc.perform(auth(post("/api/v1/ai/chat/actions/nope/confirm"), user)).andExpect(status().isNotFound());
        mvc.perform(auth(post(confirm), user)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("added"));
        assertThat(favorites.existsByUserAndImdbId(user, MATRIX)).isTrue();
        mvc.perform(auth(post(confirm), user)).andExpect(status().isConflict());

        // Declined and expired proposals change nothing.
        ChatEvent.ProposedAction declined = tools.execute(new ToolCall("2", ChatTools.PROPOSE_ADD,
                "{\"imdb_id\":\"" + MATRIX + "\",\"list\":\"favorites\"}"), new ChatTools.TurnContext(user.getId(), null)).action();
        mvc.perform(auth(post("/api/v1/ai/chat/actions/" + declined.id() + "/decline"), user))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("declined"));
        mvc.perform(auth(post("/api/v1/ai/chat/actions/" + declined.id() + "/confirm"), user)).andExpect(status().isConflict());
        ChatEvent.ProposedAction expired = tools.execute(new ToolCall("3", ChatTools.PROPOSE_ADD,
                "{\"imdb_id\":\"" + MATRIX + "\",\"list\":\"favorites\"}"), new ChatTools.TurnContext(user.getId(), null)).action();
        jdbc.update("update ai_pending_actions set expires_at = now() - interval '1 minute' where id = ?", UUID.fromString(expired.id()));
        mvc.perform(auth(post("/api/v1/ai/chat/actions/" + expired.id() + "/confirm"), user)).andExpect(status().isConflict());
    }

    @Test
    void historyToolSeesOnlyOwnListsWithoutNamesAndGroupProposalsWork() throws Exception {
        User me = user("Marta", SubscriptionPlan.SOLO);
        User partner = user("Taras", SubscriptionPlan.SOLO);
        me.setPartnerId(partner.getId());
        partner.setPartnerId(me.getId());
        users.save(me);
        users.save(partner);
        coupleMovies.save(CoupleMovie.builder().coupleKey(CoupleMovie.buildCoupleKey(me.getId(), partner.getId()))
                .imdbId(MATRIX).title("The Matrix").addedByUserId(me.getId()).userYouAdded(true).partnerAdded(true)
                .user1Id(me.getId()).user1Rating(4.0).user2Id(partner.getId()).user2Rating(5.0).build());
        WatchGroup group = groups.save(WatchGroup.builder().name("Friday crew").ownerId(me.getId())
                .groupKey(UUID.randomUUID().toString()).build());
        members.save(WatchGroupMember.builder().groupId(group.getId()).userId(me.getId()).build());
        WatchGroupMovie gm = groupMovies.save(WatchGroupMovie.builder().groupId(group.getId()).imdbId(MATRIX)
                .title("The Matrix").addedByUserId(me.getId()).build());
        groupRatings.save(WatchGroupMovieRating.builder().groupMovieId(gm.getId()).userId(me.getId()).rating(3.0).wantsToWatch(true).build());

        ChatTools.TurnContext ctx = new ChatTools.TurnContext(me.getId(), null);
        String history = tools.execute(new ToolCall("1", ChatTools.HISTORY, "{}"), ctx).json();
        JsonNode h = json.readTree(history);
        assertThat(h.at("/couple_list/0/both_want_it").asBoolean()).isTrue();
        assertThat(h.at("/couple_list/0/my_rating").asDouble()).isEqualTo(4.0);
        assertThat(h.at("/couple_list/0/partner_rating").asDouble()).isEqualTo(5.0);
        assertThat(h.at("/groups/0/group_ref").asText()).isEqualTo("g1");
        assertThat(h.at("/groups/0/films/0/average_rating").asDouble()).isEqualTo(3.0);
        assertThat(history).doesNotContain("Taras").doesNotContain(partner.getEmail()).doesNotContain(group.getGroupKey());

        assertThat(tools.execute(new ToolCall("2", ChatTools.PROPOSE_ADD, "{\"imdb_id\":\"" + MATRIX + "\",\"list\":\"group\",\"group_ref\":\"g2\"}"), ctx)
                .json()).contains("Unknown group_ref");
        ChatEvent.ProposedAction toGroup = tools.execute(new ToolCall("3", ChatTools.PROPOSE_ADD,
                "{\"imdb_id\":\"" + MATRIX + "\",\"list\":\"group\",\"group_ref\":\"g1\"}"), ctx).action();
        assertThat(actions.findById(UUID.fromString(toGroup.id())).orElseThrow().getGroupKey()).isEqualTo(group.getGroupKey());
        mvc.perform(auth(post("/api/v1/ai/chat/actions/" + toGroup.id() + "/confirm"), me)).andExpect(status().isOk());

        User single = user("Single", SubscriptionPlan.SOLO);
        ChatTools.TurnContext solo = new ChatTools.TurnContext(single.getId(), null);
        assertThat(tools.execute(new ToolCall("4", ChatTools.PROPOSE_ADD, "{\"imdb_id\":\"" + MATRIX + "\",\"list\":\"couple\"}"), solo)
                .json()).contains("no partner");
        assertThat(tools.execute(new ToolCall("5", ChatTools.PROPOSE_ADD, "{\"imdb_id\":\"tt0\",\"list\":\"favorites\"}"), solo)
                .json()).contains("not in the CoupleMovie catalogue");
        assertThat(tools.execute(new ToolCall("6", ChatTools.DETAILS, "{\"imdb_id\":\"" + MATRIX + "\"}"), solo).json())
                .contains("A hacker learns");
        assertThat(tools.execute(new ToolCall("7", ChatTools.WHERE_TO_WATCH, "{\"imdb_id\":\"" + MATRIX + "\"}"), solo).json())
                .contains("\"services\":[]");
        assertThat(tools.execute(new ToolCall("8", "rm_rf", "{}"), solo).json()).contains("Unknown tool");
        assertThat(tools.execute(new ToolCall("9", ChatTools.SEARCH, "not json"), solo).json()).contains("JSON object");
        assertThat(tools.execute(new ToolCall("10", ChatTools.SEARCH, "{\"query\":\"\"}"), solo).json()).contains("query must be");
        assertThat(tools.execute(new ToolCall("11", ChatTools.HISTORY, "{}"), solo).json()).contains("No partner linked");
    }

    // ---------------------------------------------------------------- helpers

    private User user(String firstName, SubscriptionPlan plan) {
        int n = SEQ.incrementAndGet();
        return users.save(User.builder().email("chat_" + n + "@example.com").displayUsername("chat_user_" + n)
                .password(passwordEncoder.encode("password123")).firstName(firstName).lastName("Tester")
                .role(Role.USER).isVerified(true).subscriptionPlan(plan).build());
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder req, User user) {
        return req.header("Authorization", "Bearer " + jwt.generateToken(users.findById(user.getId()).orElseThrow()));
    }

    private String stream(User user, Map<String, String> body) throws Exception {
        return stream(user, body, "en");
    }

    private String stream(User user, Map<String, String> body, String acceptLanguage) throws Exception {
        MvcResult started = mvc.perform(auth(post("/api/v1/ai/chat/stream"), user)
                        .header("Accept-Language", acceptLanguage)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(request().asyncStarted()).andReturn();
        started.getAsyncResult(20_000);
        mvc.perform(asyncDispatch(started)).andExpect(status().isOk());
        return started.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }

    /** Parses "event:x\ndata:{...}\n\n" blocks into {"event": x, "data": {...}}. */
    private List<JsonNode> events(String body) throws Exception {
        List<JsonNode> out = new ArrayList<>();
        for (String block : body.split("\n\n")) {
            String event = null;
            StringBuilder data = new StringBuilder();
            for (String line : block.split("\n")) {
                if (line.startsWith("event:")) {
                    event = line.substring(6).strip();
                } else if (line.startsWith("data:")) {
                    data.append(line.substring(5));
                }
            }
            if (event != null) {
                out.add(json.createObjectNode().put("event", event).set("data", json.readTree(data.toString())));
            }
        }
        return out;
    }
}
