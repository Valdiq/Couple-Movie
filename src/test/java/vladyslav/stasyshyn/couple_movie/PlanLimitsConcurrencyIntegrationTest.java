package vladyslav.stasyshyn.couple_movie;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.entity.CoupleMovie;
import vladyslav.stasyshyn.couple_movie.entity.CoupleRequest;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMember;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupRequest;
import vladyslav.stasyshyn.couple_movie.exception.ConflictException;
import vladyslav.stasyshyn.couple_movie.exception.SubscriptionLimitExceededException;
import vladyslav.stasyshyn.couple_movie.limits.PlanUsageService;
import vladyslav.stasyshyn.couple_movie.model.RequestStatus;
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.repository.CoupleMovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.CoupleRequestRepository;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserFavoriteRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMemberRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupRequestRepository;
import vladyslav.stasyshyn.couple_movie.service.CoupleMovieService;
import vladyslav.stasyshyn.couple_movie.service.CoupleService;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.MovieSearchService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;
import vladyslav.stasyshyn.couple_movie.service.WatchGroupService;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * IMP-08 (D-17, T-03, D-11, D-14): plan limits and invariants hold under parallel requests.
 * Every scenario fires its requests at the same moment from many threads.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class PlanLimitsConcurrencyIntegrationTest {

    private static final String PASSWORD = "password123";
    private static final AtomicInteger SEQ = new AtomicInteger();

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
    private MovieSearchService movieSearchService;
    @MockBean
    private OmdbService omdbService;
    @MockBean
    private EmailService emailService;

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private MovieRepository movieRepository;
    @Autowired
    private UserFavoriteRepository userFavoriteRepository;
    @Autowired
    private CoupleMovieRepository coupleMovieRepository;
    @Autowired
    private WatchGroupMemberRepository memberRepository;
    @Autowired
    private WatchGroupRequestRepository groupRequestRepository;
    @Autowired
    private CoupleMovieService coupleMovieService;
    @Autowired
    private CoupleService coupleService;
    @Autowired
    private WatchGroupService watchGroupService;
    @Autowired
    private PlanUsageService planUsageService;
    @Autowired
    private CoupleRequestRepository coupleRequestRepository;

    // ---- favourites (T-03) ----

    @Test
    void thirtyParallelFavouriteAddsStopAtTheFreeLimitOf15() throws Exception {
        String email = "fav_race@example.com";
        String token = registerAndLogin(email, "favrace");
        List<String> ids = movies("ttfav", 30);

        List<Callable<Integer>> calls = new ArrayList<>();
        for (String id : ids) {
            calls.add(() -> mockMvc.perform(post("/api/v1/favorites").header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(Map.of("imdb_id", id))))
                    .andReturn().getResponse().getStatus());
        }
        List<Object> results = runTogether(calls);

        User user = userRepository.findByEmail(email).orElseThrow();
        assertThat(results).filteredOn(r -> Integer.valueOf(200).equals(r)).hasSize(15);
        assertThat(results).filteredOn(r -> Integer.valueOf(403).equals(r)).hasSize(15);
        assertThat(userFavoriteRepository.countByUser(user)).isEqualTo(15);

        // A paid user is not limited. Re-add a film that won the race (which ones win is random): duplicate, 409.
        String saved = ids.get(results.indexOf(200));
        user.setSubscriptionPlan(SubscriptionPlan.PRO);
        userRepository.save(user);
        mockMvc.perform(post("/api/v1/favorites").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(Map.of("imdb_id", saved))))
                .andExpect(status().isConflict());
        assertThat(userFavoriteRepository.countByUser(user)).isEqualTo(15);
    }

    // ---- couple list (D-17) ----

    @Test
    void parallelAddsByBothPartnersStopAtTheCoupleLimitButMatchesStillWork() throws Exception {
        User a = user(SubscriptionPlan.FREE);
        User b = user(SubscriptionPlan.FREE);
        link(a, b);
        List<String> ids = movies("ttcpl", 30);

        List<Callable<Object>> calls = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            Long who = i % 2 == 0 ? a.getId() : b.getId();
            String id = ids.get(i);
            calls.add(() -> coupleMovieService.addMovie(reload(who), Map.of("imdb_id", id)));
        }
        List<Object> results = runTogether(calls);

        String key = CoupleMovie.buildCoupleKey(a.getId(), b.getId());
        assertThat(coupleMovieRepository.countByCoupleKey(key)).isEqualTo(15);
        assertThat(results).filteredOn(r -> r instanceof SubscriptionLimitExceededException).hasSize(15);

        // The list is full, but the partner can still match a film that is already on it.
        CoupleMovie onList = coupleMovieRepository.findByCoupleKey(key).get(0);
        Long partner = onList.getAddedByUserId().equals(a.getId()) ? b.getId() : a.getId();
        coupleMovieService.addMovie(reload(partner), Map.of("imdb_id", onList.getImdbId()));
        assertThat(coupleMovieRepository.findByCoupleKeyAndImdbId(key, onList.getImdbId()).orElseThrow().isPartnerAdded()).isTrue();
        assertThat(coupleMovieRepository.countByCoupleKey(key)).isEqualTo(15);
    }

    // ---- couple accept (D-11) ----

    @Test
    void aSenderWithManyInvitesCanOnlyBeLinkedOnce() throws Exception {
        User sender = user(SubscriptionPlan.FREE);
        List<User> receivers = new ArrayList<>();
        List<Long> requestIds = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            User r = user(SubscriptionPlan.FREE);
            receivers.add(r);
            requestIds.add(coupleService.sendInvite(reload(sender.getId()), r.getDisplayUsername()).getId());
        }

        List<Callable<Object>> calls = new ArrayList<>();
        for (int i = 0; i < receivers.size(); i++) {
            Long receiverId = receivers.get(i).getId();
            Long requestId = requestIds.get(i);
            calls.add(() -> {
                coupleService.acceptInvite(reload(receiverId), requestId);
                return "ok";
            });
        }
        List<Object> results = runTogether(calls);

        assertThat(results).filteredOn("ok"::equals).hasSize(1);
        assertThat(results).filteredOn(r -> !"ok".equals(r)).allMatch(r -> r instanceof ConflictException);
        User linkedSender = reload(sender.getId());
        assertThat(linkedSender.getPartnerId()).isNotNull();
        assertThat(reload(linkedSender.getPartnerId()).getPartnerId()).isEqualTo(sender.getId());
        assertThat(receivers.stream().map(r -> reload(r.getId()).getPartnerId()).filter(p -> p != null)).hasSize(1);
        // The other invitations are no longer pending.
        assertThat(requestIds.stream().map(this::statusOf).filter(RequestStatus.PENDING::equals)).isEmpty();
    }

    @Test
    void aReceiverAcceptingSeveralInvitesInParallelGetsOnePartner() throws Exception {
        User receiver = user(SubscriptionPlan.FREE);
        List<Long> requestIds = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            User s = user(SubscriptionPlan.FREE);
            requestIds.add(coupleService.sendInvite(reload(s.getId()), receiver.getDisplayUsername()).getId());
        }

        List<Callable<Object>> calls = new ArrayList<>();
        for (Long requestId : requestIds) {
            calls.add(() -> {
                coupleService.acceptInvite(reload(receiver.getId()), requestId);
                return "ok";
            });
        }
        List<Object> results = runTogether(calls);

        assertThat(results).filteredOn("ok"::equals).hasSize(1);
        User linked = reload(receiver.getId());
        assertThat(reload(linked.getPartnerId()).getPartnerId()).isEqualTo(receiver.getId());
    }

    @Test
    void theDatabaseRejectsTwoUsersWithTheSamePartner() {
        User a = user(SubscriptionPlan.FREE);
        User b = user(SubscriptionPlan.FREE);
        User c = user(SubscriptionPlan.FREE);
        link(a, b);
        User third = reload(c.getId());
        third.setPartnerId(a.getId());
        assertThatThrownBy(() -> userRepository.saveAndFlush(third)).isInstanceOf(DataIntegrityViolationException.class);
    }

    // ---- group join (D-14) ----

    @Test
    void parallelInvitationAcceptsNeverPassTheGroupMaximum() throws Exception {
        User owner = user(SubscriptionPlan.PRO);
        String groupKey = watchGroupService.createGroup(reload(owner.getId()), "race group").getGroupKey();
        Long groupId = watchGroupService.getUserGroups(reload(owner.getId())).get(0).getId();

        List<Callable<Object>> calls = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            User invitee = user(SubscriptionPlan.PRO);
            watchGroupService.inviteByUsername(reload(owner.getId()), invitee.getDisplayUsername());
            Long requestId = groupRequestRepository.findByGroupIdAndUserIdAndStatus(groupId, invitee.getId(), RequestStatus.PENDING)
                    .orElseThrow().getId();
            calls.add(() -> watchGroupService.acceptInvitation(reload(invitee.getId()), requestId));
        }
        List<Object> results = runTogether(calls);

        assertThat(memberRepository.countByGroupId(groupId)).isEqualTo(7);
        assertThat(results).filteredOn(r -> r instanceof ConflictException).hasSize(6);
        assertThat(groupKey).isNotBlank();
    }

    @Test
    void parallelJoinRequestAcceptsNeverPassTheGroupMaximum() throws Exception {
        User owner = user(SubscriptionPlan.PRO);
        String groupKey = watchGroupService.createGroup(reload(owner.getId()), "join race").getGroupKey();
        Long groupId = watchGroupService.getUserGroups(reload(owner.getId())).get(0).getId();

        List<Callable<Object>> calls = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            User joiner = user(SubscriptionPlan.PRO);
            watchGroupService.joinGroup(reload(joiner.getId()), groupKey);
            Long requestId = groupRequestRepository.findByGroupIdAndUserIdAndStatus(groupId, joiner.getId(), RequestStatus.PENDING)
                    .orElseThrow().getId();
            calls.add(() -> watchGroupService.acceptRequest(reload(owner.getId()), requestId));
        }
        List<Object> results = runTogether(calls);

        assertThat(memberRepository.countByGroupId(groupId)).isEqualTo(7);
        assertThat(results).filteredOn(r -> r instanceof ConflictException).hasSize(6);
    }

    @Test
    void acceptingAJoinRequestNeedsAPendingRequestFromAPaidUser() {
        User owner = user(SubscriptionPlan.PRO);
        String groupKey = watchGroupService.createGroup(reload(owner.getId()), "checks").getGroupKey();
        Long groupId = watchGroupService.getUserGroups(reload(owner.getId())).get(0).getId();
        User joiner = user(SubscriptionPlan.PRO);
        watchGroupService.joinGroup(reload(joiner.getId()), groupKey);
        WatchGroupRequest req = groupRequestRepository.findByGroupIdAndUserIdAndStatus(groupId, joiner.getId(), RequestStatus.PENDING)
                .orElseThrow();

        User downgraded = reload(joiner.getId());
        downgraded.setSubscriptionPlan(SubscriptionPlan.FREE);
        userRepository.save(downgraded);
        assertThatThrownBy(() -> watchGroupService.acceptRequest(reload(owner.getId()), req.getId()))
                .isInstanceOf(SubscriptionLimitExceededException.class);

        req.setStatus(RequestStatus.REJECTED);
        groupRequestRepository.save(req);
        assertThatThrownBy(() -> watchGroupService.acceptRequest(reload(owner.getId()), req.getId()))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void theDatabaseKeepsAUserInOneGroup() {
        User a = user(SubscriptionPlan.PRO);
        User b = user(SubscriptionPlan.PRO);
        watchGroupService.createGroup(reload(a.getId()), "one");
        Long groupB = groupIdOf(watchGroupService.createGroup(reload(b.getId()), "two").getGroupKey(), b);
        assertThatThrownBy(() -> memberRepository.saveAndFlush(WatchGroupMember.builder().groupId(groupB).userId(a.getId()).build()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // ---- usage counters (D-17) ----

    @Test
    void parallelAiSearchesAndSurpriseRollsCountExactlyTheDailyLimit() throws Exception {
        User u = user(SubscriptionPlan.FREE);
        List<Callable<Boolean>> searches = new ArrayList<>();
        List<Callable<Boolean>> rolls = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            searches.add(() -> planUsageService.tryConsumeAiSearch(u.getId()));
            rolls.add(() -> planUsageService.tryConsumeSurpriseMe(u.getId()));
        }
        assertThat(runTogether(searches)).filteredOn(Boolean.TRUE::equals).hasSize(3);
        assertThat(runTogether(rolls)).filteredOn(Boolean.TRUE::equals).hasSize(3);

        // Saving a stale copy of the user (as profile updates do) does not reset the counters.
        User stale = reload(u.getId());
        stale.setFirstName("Renamed");
        stale.setAiSearchPromptsToday(0);
        userRepository.save(stale);
        assertThat(planUsageService.tryConsumeAiSearch(u.getId())).isFalse();
    }

    @Test
    void freeAiChatAllowsThreeMessagesPerIsoWeekAndResetsOnMonday() throws Exception {
        User u = user(SubscriptionPlan.FREE);
        LocalDate monday = LocalDate.of(2026, 12, 14);
        LocalDate sunday = monday.plusDays(6);

        List<Callable<Boolean>> calls = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            calls.add(() -> planUsageService.tryConsumeAiChat(u.getId(), sunday));
        }
        assertThat(runTogether(calls)).filteredOn(Boolean.TRUE::equals).hasSize(3);
        assertThat(planUsageService.tryConsumeAiChat(u.getId(), monday)).isFalse();
        assertThat(planUsageService.tryConsumeAiChat(u.getId(), monday.plusDays(7))).isTrue();
        assertThat(reload(u.getId()).getAiChatMessagesThisWeek()).isEqualTo(1);
        assertThat(reload(u.getId()).getAiChatWeekStart()).isEqualTo(monday.plusDays(7));
    }

    // ---- helpers ----

    /** Runs all calls at the same moment; each result is the value returned or the exception thrown. */
    private <T> List<Object> runTogether(List<Callable<T>> calls) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(calls.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (Callable<T> call : calls) {
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        return call.call();
                    } catch (Exception e) {
                        return e;
                    }
                }));
            }
            start.countDown();
            List<Object> results = new ArrayList<>();
            for (Future<Object> f : futures) {
                results.add(f.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private User user(SubscriptionPlan plan) {
        int n = SEQ.incrementAndGet();
        User u = new User();
        u.setEmail("race" + n + "@example.com");
        u.setDisplayUsername("race" + n);
        u.setFirstName("Race" + n);
        u.setRole(Role.USER);
        u.setVerified(true);
        u.setSubscriptionPlan(plan);
        return userRepository.save(u);
    }

    private User reload(Long id) {
        return userRepository.findById(id).orElseThrow();
    }

    private void link(User a, User b) {
        User x = reload(a.getId());
        User y = reload(b.getId());
        x.setPartnerId(y.getId());
        y.setPartnerId(x.getId());
        userRepository.saveAll(List.of(x, y));
        a.setPartnerId(b.getId());
        b.setPartnerId(a.getId());
    }

    private List<String> movies(String prefix, int count) {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String id = prefix + i;
            movieRepository.save(Movie.builder().imdbId(id).title("Film " + id).build());
            ids.add(id);
        }
        return ids;
    }

    private RequestStatus statusOf(Long coupleRequestId) {
        return coupleRequestRepository.findById(coupleRequestId).map(CoupleRequest::getStatus).orElseThrow();
    }

    private Long groupIdOf(String groupKey, User member) {
        return watchGroupService.getUserGroups(reload(member.getId())).stream()
                .filter(g -> g.getGroupKey().equals(groupKey)).findFirst().orElseThrow().getId();
    }

    private String registerAndLogin(String email, String username) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("firstName", "Test", "lastName", "User",
                                "username", username, "email", email, "password", PASSWORD))))
                .andExpect(status().isOk());
        User user = userRepository.findByEmail(email).orElseThrow();
        user.setVerified(true);
        userRepository.save(user);
        String body = mockMvc.perform(post("/api/v1/auth/authenticate").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("token").asText();
    }
}
