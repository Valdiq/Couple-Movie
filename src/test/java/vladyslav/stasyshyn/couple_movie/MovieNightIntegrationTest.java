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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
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
import vladyslav.stasyshyn.couple_movie.night.MovieNightService;
import vladyslav.stasyshyn.couple_movie.night.NightTime;
import vladyslav.stasyshyn.couple_movie.push.PushCategory;
import vladyslav.stasyshyn.couple_movie.push.PushNotifier;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMemberRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;
import vladyslav.stasyshyn.couple_movie.vote.GroupVoteService;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.time.zone.ZoneOffsetTransition;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * F-12: movie-night planner. Only the couple or the group's members see a night (404 otherwise); planning needs Duo
 * or the host's Group plan; times keep their zone across daylight-saving changes; each reminder goes out once even with
 * two schedulers; RSVPs; the F-11 vote fills the film in; "watched" puts the film on the list for sealed ratings.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class MovieNightIntegrationTest {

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

    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    private static final AtomicInteger SEQ = new AtomicInteger();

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
    @Autowired private MovieNightService service;
    @Autowired private GroupVoteService votes;

    @BeforeEach
    void resetPush() {
        clearInvocations(push);
        reset(emailService);
    }

    // ------------------------------------------------------------------ R-27 emails

    @Test
    void theOthersGetAnEmailInTheirLanguageWhenANightIsPlannedChangedOrCancelledUnlessTheyTurnedItOff() throws Exception {
        Couple c = couple(true);
        String bEmail = users.findById(c.b().getId()).orElseThrow().getEmail();
        String aEmail = users.findById(c.a().getId()).orElseThrow().getEmail();
        mvc.perform(json(put("/api/v1/push/language"), c.b(), "{\"lang\":\"uk-UA\"}")).andExpect(status().isNoContent());
        mvc.perform(put("/api/v1/push/language").contentType(MediaType.APPLICATION_JSON).content("{\"lang\":\"pl\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(json(put("/api/v1/push/language"), c.b(), "{}")).andExpect(status().isBadRequest());

        String film = film();
        long night = id(planCouple(c.a(), body(ahead(Duration.ofDays(3)), film, false)).andExpect(status().isCreated()));
        verify(emailService, timeout(5000)).sendNotificationEmail(eq(bEmail), eq("CoupleMovie - Запрошення на кіновечір"),
                contains("/Couple?night=" + night));
        verify(emailService, timeout(5000)).sendNotificationEmail(eq(bEmail), anyString(), contains("Night Film " + film));

        mvc.perform(json(put("/api/v1/movie-nights/" + night), c.b(), body(ahead(Duration.ofDays(4)), film, false)))
                .andExpect(status().isOk());
        verify(emailService, timeout(5000)).sendNotificationEmail(eq(aEmail), eq("CoupleMovie - Movie night changed"), anyString());

        // B turns the email off: cancelling by A reaches B by push only.
        mvc.perform(json(put("/api/v1/push/preferences"), c.b(), "{\"emailMovieNights\":false}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.emailMovieNights").value(false)).andExpect(jsonPath("$.movieNights").value(true));
        clearInvocations(emailService);
        mvc.perform(auth(post("/api/v1/movie-nights/" + night + "/cancel"), c.a())).andExpect(status().isOk());
        verify(push).notify(eq(c.b().getId()), eq(PushCategory.MOVIE_NIGHT_CANCELLED), anyMap(), anyString(), anyString());
        Thread.sleep(300);
        verify(emailService, never()).sendNotificationEmail(anyString(), anyString(), anyString());

        // A group night: the other members, not the planner, never an unverified address; a failing mail server
        // never breaks the request.
        Group g = group(true);
        User unverified = users.findById(g.c().getId()).orElseThrow();
        unverified.setVerified(false);
        users.save(unverified);
        reset(emailService);
        doThrow(new IllegalStateException("smtp down")).when(emailService).sendNotificationEmail(anyString(), anyString(), anyString());
        planGroup(g, g.host(), body(ahead(Duration.ofDays(2)), null, false)).andExpect(status().isCreated());
        verify(emailService, timeout(5000)).sendNotificationEmail(eq(users.findById(g.b().getId()).orElseThrow().getEmail()),
                eq("CoupleMovie - Movie night planned"), contains("Group: Friday"));
        Thread.sleep(300);
        verify(emailService, times(1)).sendNotificationEmail(anyString(), anyString(), anyString());
    }

    // ------------------------------------------------------------------ access and entitlement

    @Test
    void theGroupListItsVoteAndItsNightShowTranslatedTitles() throws Exception {
        Group g = group(true);
        User host = users.findById(g.group().getOwnerId()).orElseThrow();
        String film = g.films().get(0);
        jdbc.update("INSERT INTO movie_translations (imdb_id, language, title, source) VALUES (?, 'uk', 'Нічний фільм', 'TMDB')", film);
        String groupUrl = "/api/v1/group-watch/" + g.group().getGroupKey();
        mvc.perform(json(post(groupUrl + "/movies"), host, "{\"imdb_id\":\"" + film + "\"}")).andExpect(status().isOk());

        mvc.perform(auth(get(groupUrl), host).header("Accept-Language", "uk")).andExpect(status().isOk())
                .andExpect(jsonPath("$.movies[?(@.imdbId=='" + film + "')].title").value("Нічний фільм"));
        mvc.perform(auth(get(groupUrl), host)).andExpect(status().isOk())
                .andExpect(jsonPath("$.movies[?(@.imdbId=='" + film + "')].title").value("Night Film " + film));

        long vote = startVote(g, host);
        mvc.perform(auth(get("/api/v1/group-votes/" + vote), host).header("Accept-Language", "uk")).andExpect(status().isOk())
                .andExpect(jsonPath("$.candidates[?(@.imdbId=='" + film + "')].title").value("Нічний фільм"));

        long night = id(mvc.perform(json(post("/api/v1/movie-nights/groups/" + g.group().getId()), host,
                body(ahead(Duration.ofDays(3)), film, false))).andExpect(status().isCreated()));
        mvc.perform(auth(get("/api/v1/movie-nights/" + night), host).header("Accept-Language", "uk")).andExpect(status().isOk())
                .andExpect(jsonPath("$.film.title").value("Нічний фільм"));
    }

    @Test
    void aCouplesNightIsOnlyForTheTwoPartnersAndPlanningNeedsDuo() throws Exception {
        Couple c = couple(false);
        User outsider = user();
        mvc.perform(get("/api/v1/movie-nights/couple")).andExpect(status().isUnauthorized());
        mvc.perform(auth(get("/api/v1/movie-nights/couple"), outsider)).andExpect(status().isNotFound());

        mvc.perform(auth(get("/api/v1/movie-nights/couple"), c.a())).andExpect(status().isOk())
                .andExpect(jsonPath("$.entitled").value(false)).andExpect(jsonPath("$.unlockPlan").value("DUO"));
        planCouple(c.a(), body(ahead(Duration.ofDays(3)), null, false)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PLAN_REQUIRED"));

        duo(c.b());
        long night = id(planCouple(c.a(), body(ahead(Duration.ofDays(3)), film(), false))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.kind").value("COUPLE"))
                .andExpect(jsonPath("$.myAnswer").value("YES")).andExpect(jsonPath("$.canEdit").value(true))
                .andExpect(jsonPath("$.film.title").exists()));
        verify(push).notify(eq(c.b().getId()), eq(PushCategory.MOVIE_NIGHT_PLANNED), anyMap(), eq("/Couple?night=" + night), anyString());
        verify(push, never()).notify(eq(c.a().getId()), eq(PushCategory.MOVIE_NIGHT_PLANNED), anyMap(), anyString(), anyString());
        mvc.perform(auth(get("/api/v1/movie-nights/couple"), c.b())).andExpect(jsonPath("$.entitled").value(true))
                .andExpect(jsonPath("$.upcoming[0].id").value(night))
                .andExpect(jsonPath("$.upcoming[0].people.length()").value(2));

        // Another couple, a stranger and an unlinked partner get 404 on every call.
        Couple other = couple(true);
        for (User who : List.of(outsider, other.a())) {
            for (MockHttpServletRequestBuilder call : nightCalls(night)) {
                mvc.perform(auth(call, who)).andExpect(status().isNotFound());
            }
        }
        unlink(c);
        mvc.perform(auth(get("/api/v1/movie-nights/" + night), c.a())).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT status FROM movie_nights WHERE id = ?", String.class, night)).isEqualTo("PLANNED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM movie_night_rsvps WHERE night_id = ?", Integer.class, night)).isEqualTo(1);
    }

    @Test
    void aGroupNightIsForMembersAndOnlyThePlannerOrTheHostChangesIt() throws Exception {
        Group g = group(false);
        String base = "/api/v1/movie-nights/groups/" + g.group().getId();
        mvc.perform(auth(get(base), g.c())).andExpect(jsonPath("$.entitled").value(false))
                .andExpect(jsonPath("$.unlockPlan").value("GROUP"));
        planGroup(g, g.b(), body(ahead(Duration.ofDays(2)), null, false)).andExpect(status().isForbidden());
        groupPlan(g.host());
        mvc.perform(auth(get(base), g.outsider())).andExpect(status().isNotFound());
        planGroup(g, g.outsider(), body(ahead(Duration.ofDays(2)), null, false)).andExpect(status().isNotFound());

        long night = id(planGroup(g, g.b(), body(ahead(Duration.ofDays(2)), null, false)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.film").doesNotExist()));
        verify(push, times(2)).notify(anyLong(), eq(PushCategory.MOVIE_NIGHT_PLANNED), anyMap(), anyString(), anyString());
        for (MockHttpServletRequestBuilder call : nightCalls(night)) {
            mvc.perform(auth(call, g.outsider())).andExpect(status().isNotFound());
        }

        // C is a member but neither the planner nor the host.
        mvc.perform(auth(get("/api/v1/movie-nights/" + night), g.c())).andExpect(jsonPath("$.canEdit").value(false));
        mvc.perform(json(put("/api/v1/movie-nights/" + night), g.c(), body(ahead(Duration.ofDays(4)), null, false)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_ALLOWED"));
        mvc.perform(auth(post("/api/v1/movie-nights/" + night + "/cancel"), g.c())).andExpect(status().isForbidden());
        rsvp(night, g.c(), "maybe").andExpect(status().isOk()).andExpect(jsonPath("$.myAnswer").value("MAYBE"));
        rsvp(night, g.c(), "NO").andExpect(jsonPath("$.myAnswer").value("NO"));
        rsvp(night, g.c(), "perhaps").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_ANSWER"));
        mvc.perform(json(post("/api/v1/movie-nights/" + night + "/rsvp"), g.c(), "[]")).andExpect(status().is4xxClientError());

        clearInvocations(push);
        mvc.perform(json(put("/api/v1/movie-nights/" + night), g.host(), body(ahead(Duration.ofDays(4)), g.films().get(0), false)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.film.imdbId").value(g.films().get(0)));
        verify(push, times(2)).notify(anyLong(), eq(PushCategory.MOVIE_NIGHT_CHANGED), anyMap(), anyString(), anyString());
        mvc.perform(auth(post("/api/v1/movie-nights/" + night + "/cancel"), g.b())).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED")).andExpect(jsonPath("$.canEdit").value(false));
        verify(push, times(2)).notify(anyLong(), eq(PushCategory.MOVIE_NIGHT_CANCELLED), anyMap(), anyString(), anyString());
        rsvp(night, g.c(), "YES").andExpect(status().isConflict());
    }

    @Test
    void plansAreValidated() throws Exception {
        Couple c = couple(true);
        String soon = ahead(Duration.ofDays(30));
        for (String bad : List.of("{}", "{\"localStart\":\"2030-01-01T20:00\"}",
                "{\"localStart\":\"soon\",\"timeZone\":\"Europe/Warsaw\"}",
                "{\"localStart\":\"2030-01-01T20:00\",\"timeZone\":\"Mars/Base\"}",
                "{\"localStart\":\"2020-01-01T20:00\",\"timeZone\":\"Europe/Warsaw\"}",
                "{\"localStart\":\"2099-01-01T20:00\",\"timeZone\":\"Europe/Warsaw\"}",
                "{\"localStart\":\"" + soon + "\",\"timeZone\":\"Europe/Warsaw\",\"imdbId\":\"nope\"}",
                "{\"localStart\":\"" + soon + "\",\"timeZone\":\"Europe/Warsaw\",\"imdbId\":\"tt0000001\"}")) {
            planCouple(c.a(), bad).andExpect(status().isBadRequest());
        }
        mvc.perform(json(post("/api/v1/movie-nights/couple"), c.a(), "{\"localStart\":5,\"timeZone\":[]}"))
                .andExpect(status().is4xxClientError());
        ZoneOffsetTransition gap = nextTransition(true);
        planCouple(c.a(), body(gap.getDateTimeBefore().plusMinutes(30).toString(), null, false))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("TIME_SKIPPED"));

        for (int i = 0; i < 10; i++) {
            planCouple(c.a(), body(ahead(Duration.ofDays(2 + i)), null, false)).andExpect(status().isCreated());
        }
        planCouple(c.a(), body(ahead(Duration.ofDays(20)), null, false)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TOO_MANY_NIGHTS"));
    }

    // ------------------------------------------------------------------ time zones and repeats

    @Test
    void aWeeklyNightKeepsItsLocalTimeAcrossADaylightSavingChangeAndCanBeSkipped() throws Exception {
        Couple c = couple(true);
        ZoneOffsetTransition change = nextTransition(false);
        LocalDateTime local = change.getDateTimeBefore().toLocalDate().minusDays(3).atTime(20, 0);
        long first = id(planCouple(c.a(), body(local.toString(), null, true)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.repeatWeekly").value(true))
                .andExpect(jsonPath("$.startsAt").value(iso(NightTime.toUtc(local, WARSAW))))
                .andExpect(jsonPath("$.timeZone").value("Europe/Warsaw")));
        // Only the planner (either partner of a couple) skips; the next night is the same local time a week later.
        mvc.perform(auth(post("/api/v1/movie-nights/" + first + "/skip"), c.b())).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SKIPPED"));
        LocalDateTime nextLocal = local.plusWeeks(1);
        JsonNode next = json.readTree(mvc.perform(auth(get("/api/v1/movie-nights/couple"), c.a()))
                .andReturn().getResponse().getContentAsString()).get("upcoming").get(0);
        assertThat(next.get("localStart").asText()).startsWith(nextLocal.toString());
        assertThat(next.get("startsAt").asText()).startsWith(NightTime.toUtc(nextLocal, WARSAW).toString());
        // Across the change the UTC hour moved by the offset difference while 20:00 stayed 20:00.
        long hours = Duration.between(NightTime.toUtc(local, WARSAW), NightTime.toUtc(nextLocal, WARSAW)).toHours();
        assertThat(hours).isNotEqualTo(168);
        verify(push).notify(eq(c.a().getId()), eq(PushCategory.MOVIE_NIGHT_CHANGED), anyMap(), anyString(), anyString());
        // The planner of the series is in by default; everyone else answers each week anew.
        assertThat(next.get("myAnswer").asText()).isEqualTo("YES");

        long single = id(planCouple(c.a(), body(ahead(Duration.ofDays(5)), null, false)));
        mvc.perform(auth(post("/api/v1/movie-nights/" + single + "/skip"), c.a())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOT_RECURRING"));
    }

    // ------------------------------------------------------------------ reminders

    @Test
    void remindersGoOutOnceAt24HoursAnd1HourToEveryoneButWhoSaidNoThenTheAfterPrompt() throws Exception {
        Group g = group(true);
        long night = id(planGroup(g, g.host(), body(ahead(Duration.ofDays(3)), g.films().get(0), true)));
        rsvp(night, g.c(), "NO").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT reminded_day_at IS NULL FROM movie_nights WHERE id = ?", Boolean.class, night)).isTrue();
        clearInvocations(push);

        service.runDueWork();
        verify(push, never()).notify(anyLong(), eq(PushCategory.MOVIE_NIGHT_DAY), anyMap(), anyString(), anyString());

        moveStart(night, "23 hours");
        assertThat(service.nextDue()).as("the timer wakes for it").hasValueSatisfying(t -> assertThat(t).isBefore(Instant.now()));
        service.runDueWork();
        service.runDueWork();
        assertThat(service.nextDue()).as("and rests once it is sent").hasValueSatisfying(t -> assertThat(t).isAfter(Instant.now()));
        verify(push).notify(eq(g.host().getId()), eq(PushCategory.MOVIE_NIGHT_DAY), anyMap(), anyString(), anyString());
        verify(push).notify(eq(g.b().getId()), eq(PushCategory.MOVIE_NIGHT_DAY), anyMap(), anyString(), anyString());
        verify(push, never()).notify(eq(g.c().getId()), eq(PushCategory.MOVIE_NIGHT_DAY), anyMap(), anyString(), anyString());

        moveStart(night, "50 minutes");
        assertThat(service.nextDue()).as("the timer wakes for it").hasValueSatisfying(t -> assertThat(t).isBefore(Instant.now()));
        service.runDueWork();
        service.runDueWork();
        assertThat(service.nextDue()).as("and rests once it is sent").hasValueSatisfying(t -> assertThat(t).isAfter(Instant.now()));
        verify(push, times(2)).notify(anyLong(), eq(PushCategory.MOVIE_NIGHT_HOUR), anyMap(), anyString(), anyString());

        moveStart(night, "-4 hours");
        assertThat(service.nextDue()).as("the timer wakes for it").hasValueSatisfying(t -> assertThat(t).isBefore(Instant.now()));
        service.runDueWork();
        service.runDueWork();
        assertThat(service.nextDue()).as("and rests once it is sent").hasValueSatisfying(t -> assertThat(t).isAfter(Instant.now()));
        verify(push, times(2)).notify(anyLong(), eq(PushCategory.MOVIE_NIGHT_AFTER), anyMap(), eq("/Group?night=" + night), anyString());
        verify(push, times(2)).notify(anyLong(), eq(PushCategory.MOVIE_NIGHT_DAY), anyMap(), anyString(), anyString());
        // A weekly night rolls on once, however often the job runs.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM movie_nights WHERE series_id = ? AND status = 'PLANNED'",
                Integer.class, night)).isEqualTo(2);
    }

    @Test
    void aNightPlannedForTonightGetsNoSeparate24HourReminderAndAStaleOneIsSkipped() throws Exception {
        Couple c = couple(true);
        long soon = id(planCouple(c.a(), body(ahead(Duration.ofMinutes(40)), null, false)));
        long tonight = id(planCouple(c.a(), body(ahead(Duration.ofHours(5)), null, false)));
        clearInvocations(push);
        service.runDueWork();
        verify(push, never()).notify(anyLong(), eq(PushCategory.MOVIE_NIGHT_DAY), anyMap(), anyString(), anyString());
        verify(push, never()).notify(anyLong(), eq(PushCategory.MOVIE_NIGHT_HOUR), anyMap(), anyString(), anyString());
        // A scheduler back late, inside the last hour, sends only the 1-hour reminder.
        jdbc.update("UPDATE movie_nights SET reminded_day_at = NULL WHERE id = ?", tonight);
        moveStart(tonight, "30 minutes");
        service.runDueWork();
        verify(push, times(2)).notify(anyLong(), eq(PushCategory.MOVIE_NIGHT_HOUR), anyMap(), eq("/Couple?night=" + tonight), anyString());
        verify(push, never()).notify(anyLong(), eq(PushCategory.MOVIE_NIGHT_DAY), anyMap(), anyString(), anyString());
        verify(push, never()).notify(anyLong(), eq(PushCategory.MOVIE_NIGHT_HOUR), anyMap(), eq("/Couple?night=" + soon), anyString());
    }

    @Test
    void twoSchedulersRunningTogetherSendEachReminderOnce() throws Exception {
        Group g = group(true);
        List<Long> nights = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            long night = id(planGroup(g, g.host(), body(ahead(Duration.ofDays(3 + i)), null, false)));
            moveStart(night, (30 + i) + " minutes");
            nights.add(night);
        }
        clearInvocations(push);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<?>> runs = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            runs.add(pool.submit(() -> {
                go.await();
                service.runDueWork();
                return null;
            }));
        }
        go.countDown();
        for (Future<?> run : runs) {
            run.get();
        }
        pool.shutdown();
        for (User member : List.of(g.host(), g.b(), g.c())) {
            verify(push, times(nights.size())).notify(eq(member.getId()), eq(PushCategory.MOVIE_NIGHT_HOUR), anyMap(), anyString(), anyString());
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM movie_nights WHERE group_id = ? AND reminded_hour_at IS NULL",
                Integer.class, g.group().getId())).isZero();
    }

    // ------------------------------------------------------------------ after the night

    @Test
    void afterTheStartTheNightIsMarkedWatchedAndTheFilmCanBeRatedInSecret() throws Exception {
        Couple c = couple(true);
        long night = id(planCouple(c.a(), body(ahead(Duration.ofDays(2)), null, false)));
        mvc.perform(auth(post("/api/v1/movie-nights/" + night + "/watched"), c.b())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOT_STARTED"));
        moveStart(night, "-2 hours");
        mvc.perform(auth(get("/api/v1/movie-nights/" + night), c.b())).andExpect(jsonPath("$.started").value(true));
        mvc.perform(auth(post("/api/v1/movie-nights/" + night + "/watched"), c.b())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NO_FILM"));
        // The film can still be chosen after the start (the time is unchanged, so it is not re-validated).
        String film = film();
        JsonNode current = json.readTree(mvc.perform(auth(get("/api/v1/movie-nights/" + night), c.b()))
                .andReturn().getResponse().getContentAsString());
        mvc.perform(json(put("/api/v1/movie-nights/" + night), c.b(),
                        body(current.get("localStart").asText(), film, false))).andExpect(status().isOk());
        mvc.perform(auth(post("/api/v1/movie-nights/" + night + "/watched"), c.b())).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WATCHED")).andExpect(jsonPath("$.watchedAt").exists());
        assertThat(jdbc.queryForObject("SELECT watch_status FROM couple_movies WHERE couple_key = ? AND imdb_id = ?",
                String.class, c.key(), film)).isEqualTo("WATCHED");
        mvc.perform(json(post("/api/v1/sealed-ratings/couple/" + film), c.a(), "{\"rating\":4.5}"))
                .andExpect(status().isOk());
        mvc.perform(auth(get("/api/v1/movie-nights/couple"), c.a())).andExpect(jsonPath("$.watched[0].id").value(night));
        mvc.perform(auth(post("/api/v1/movie-nights/" + night + "/watched"), c.a())).andExpect(status().isConflict());
    }

    // ------------------------------------------------------------------ F-11 vote hook

    @Test
    void aGroupVoteFillsTheFilmIntoItsNightAndAVoteWithoutANightMakesOne() throws Exception {
        Group g = group(true);
        long night = id(planGroup(g, g.host(), body(ahead(Duration.ofDays(1)), null, false)));
        long vote = startVote(g, g.b());
        Group other = group(true);
        long foreign = startVote(other, other.host());
        mvc.perform(json(post("/api/v1/movie-nights/" + night + "/vote"), g.b(), "{\"voteId\":" + foreign + "}"))
                .andExpect(status().isBadRequest());
        mvc.perform(json(post("/api/v1/movie-nights/" + night + "/vote"), g.b(), "{}")).andExpect(status().isBadRequest());
        mvc.perform(json(post("/api/v1/movie-nights/" + night + "/vote"), g.b(), "{\"voteId\":" + vote + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.voteId").value(vote))
                .andExpect(jsonPath("$.voteOpen").value(true));
        long second = id(planGroup(g, g.host(), body(ahead(Duration.ofDays(2)), null, false)));
        mvc.perform(json(post("/api/v1/movie-nights/" + second + "/vote"), g.b(), "{\"voteId\":" + vote + "}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VOTE_LINKED"));

        String winner = g.films().get(1);
        for (User u : List.of(g.host(), g.b(), g.c())) {
            ballot(vote, u, winner).andExpect(status().isOk());
        }
        mvc.perform(auth(get("/api/v1/movie-nights/" + night), g.c())).andExpect(jsonPath("$.film.imdbId").value(winner))
                .andExpect(jsonPath("$.voteOpen").value(false));
        mvc.perform(json(post("/api/v1/movie-nights/" + second + "/vote"), g.b(), "{\"voteId\":" + vote + "}"))
                .andExpect(status().isConflict());

        // A vote started on its own gets a night of its own, at the next half hour at least 30 minutes later.
        long alone = startVote(g, g.c());
        for (User u : List.of(g.host(), g.b(), g.c())) {
            ballot(alone, u, g.films().get(2)).andExpect(status().isOk());
        }
        var made = jdbc.queryForMap("SELECT id, imdb_id, starts_at, time_zone, created_by FROM movie_nights WHERE vote_id = ?", alone);
        assertThat(made.get("imdb_id")).isEqualTo(g.films().get(2));
        assertThat(made.get("time_zone")).isEqualTo("Europe/Warsaw");
        assertThat(((Number) made.get("created_by")).longValue()).isEqualTo(g.c().getId());
        LocalDateTime starts = ((java.sql.Timestamp) made.get("starts_at")).toLocalDateTime();
        assertThat(starts.getMinute() % 30).isZero();
        assertThat(starts).isAfter(now().plusMinutes(29));
        // The hook is idempotent.
        service.onVoteDecided(new GroupVoteService.GroupVoteDecided(alone, g.group().getId(), g.films().get(2), "x"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM movie_nights WHERE vote_id = ?", Integer.class, alone)).isEqualTo(1);
    }

    // ------------------------------------------------------------------ helpers

    private record Couple(User a, User b, String key) {
    }

    private record Group(User host, User b, User c, User outsider, WatchGroup group, List<String> films) {
    }

    private Couple couple(boolean duo) {
        User a = user();
        User b = user();
        a.setPartnerId(b.getId());
        b.setPartnerId(a.getId());
        users.save(a);
        users.save(b);
        if (duo) {
            duo(a);
        }
        return new Couple(a, b, Math.min(a.getId(), b.getId()) + ":" + Math.max(a.getId(), b.getId()));
    }

    private void unlink(Couple c) {
        User a = users.findById(c.a().getId()).orElseThrow();
        a.setPartnerId(null);
        users.save(a);
    }

    private void duo(User u) {
        User fresh = users.findById(u.getId()).orElseThrow();
        fresh.setSubscriptionPlan(SubscriptionPlan.DUO);
        users.save(fresh);
    }

    private Group group(boolean plan) {
        User host = user();
        User b = user();
        User c = user();
        User outsider = user();
        if (plan) {
            groupPlan(host);
        }
        WatchGroup group = groups.save(WatchGroup.builder().name("Friday").ownerId(host.getId())
                .groupKey(UUID.randomUUID().toString()).build());
        for (User u : List.of(host, b, c)) {
            members.save(WatchGroupMember.builder().groupId(group.getId()).userId(u.getId()).build());
        }
        List<String> films = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            films.add(film());
        }
        return new Group(host, b, c, outsider, group, films);
    }

    private void groupPlan(User host) {
        User fresh = users.findById(host.getId()).orElseThrow();
        fresh.setGroupPlanSlots(6);
        users.save(fresh);
    }

    private String film() {
        String id = "tt7" + String.format("%07d", SEQ.incrementAndGet());
        jdbc.update("INSERT INTO movies (imdb_id, title, year_val, genre) VALUES (?, ?, '2001', 'Drama')", id, "Night Film " + id);
        return id;
    }

    private long startVote(Group g, User who) throws Exception {
        String candidates = String.join(",", g.films().stream()
                .map(f -> "{\"imdbId\":\"" + f + "\",\"source\":\"LIST\"}").toList());
        return id(mvc.perform(json(post("/api/v1/group-votes/groups/" + g.group().getId()), who,
                "{\"candidates\":[" + candidates + "]}")).andExpect(status().isCreated()));
    }

    private ResultActions ballot(long vote, User who, String first) throws Exception {
        return mvc.perform(json(post("/api/v1/group-votes/" + vote + "/ballot"), who, "{\"ranking\":[\"" + first + "\"]}"));
    }

    private List<MockHttpServletRequestBuilder> nightCalls(long night) {
        String base = "/api/v1/movie-nights/" + night;
        String plan = body(ahead(Duration.ofDays(6)), null, false);
        return List.of(get(base),
                put(base).contentType(MediaType.APPLICATION_JSON).content(plan),
                post(base + "/rsvp").contentType(MediaType.APPLICATION_JSON).content("{\"answer\":\"YES\"}"),
                post(base + "/vote").contentType(MediaType.APPLICATION_JSON).content("{\"voteId\":1}"),
                post(base + "/watched"), post(base + "/skip"), post(base + "/cancel"));
    }

    private ResultActions planCouple(User who, String body) throws Exception {
        return mvc.perform(json(post("/api/v1/movie-nights/couple"), who, body));
    }

    private ResultActions planGroup(Group g, User who, String body) throws Exception {
        return mvc.perform(json(post("/api/v1/movie-nights/groups/" + g.group().getId()), who, body));
    }

    private ResultActions rsvp(long night, User who, String answer) throws Exception {
        return mvc.perform(json(post("/api/v1/movie-nights/" + night + "/rsvp"), who, "{\"answer\":\"" + answer + "\"}"));
    }

    /** Moves the night's start to now plus a Postgres interval, as if that much time had passed. */
    private void moveStart(long night, String interval) {
        jdbc.update("UPDATE movie_nights SET starts_at = (now() AT TIME ZONE 'UTC') + ?::interval WHERE id = ?", interval, night);
    }

    private static String body(String localStart, String imdbId, boolean weekly) {
        return "{\"localStart\":\"" + localStart + "\",\"timeZone\":\"Europe/Warsaw\""
                + (imdbId == null ? "" : ",\"imdbId\":\"" + imdbId + "\"") + ",\"repeatWeekly\":" + weekly + "}";
    }

    /** The Warsaw wall-clock time this far ahead, to the minute. */
    private static String ahead(Duration d) {
        return NightTime.toLocal(now().plus(d), WARSAW).truncatedTo(ChronoUnit.MINUTES).toString();
    }

    /** The next Warsaw clock change at least 5 days away; {@code gap} picks a spring-forward one. */
    private static ZoneOffsetTransition nextTransition(boolean gap) {
        Instant from = Instant.now().plus(Duration.ofDays(5));
        ZoneOffsetTransition t = WARSAW.getRules().nextTransition(from);
        while (gap && !t.isGap()) {
            t = WARSAW.getRules().nextTransition(t.getInstant());
        }
        return t;
    }

    private static String iso(LocalDateTime t) {
        return t.toString().length() == 16 ? t + ":00" : t.toString();
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder req, User u) {
        return req.header("Authorization", "Bearer " + jwt.generateToken(users.findById(u.getId()).orElseThrow()));
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder req, User u, String body) {
        return auth(req, u).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private long id(ResultActions created) throws Exception {
        return json.readTree(created.andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    private User user() {
        int n = SEQ.incrementAndGet();
        return users.save(User.builder().email("night_" + n + "_" + UUID.randomUUID() + "@example.com")
                .displayUsername("night_" + n + "_" + UUID.randomUUID().toString().substring(0, 6))
                .password("x").firstName("Night").lastName("Tester").role(Role.USER).isVerified(true)
                .subscriptionPlan(SubscriptionPlan.FREE).build());
    }
}
