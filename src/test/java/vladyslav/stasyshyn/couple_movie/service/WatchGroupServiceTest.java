package vladyslav.stasyshyn.couple_movie.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.SubscriptionLimitExceededException;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.repository.*;

import vladyslav.stasyshyn.couple_movie.dto.WatchGroupResponse;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroup;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMember;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMovie;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMovieRating;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WatchGroupServiceTest {

    @Mock
    private WatchGroupRepository groupRepository;
    @Mock
    private WatchGroupMemberRepository memberRepository;
    @Mock
    private WatchGroupMovieRepository groupMovieRepository;
    @Mock
    private WatchGroupMovieRatingRepository ratingRepository;
    @Mock
    private MovieRepository movieRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private vladyslav.stasyshyn.couple_movie.repository.WatchGroupRequestRepository requestRepository;
    @Mock
    private vladyslav.stasyshyn.couple_movie.limits.EntitlementService entitlements;

    @InjectMocks
    private WatchGroupService watchGroupService;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    void createGroup_needsTheGroupPlan() {
        User user = new User();
        user.setId(1L);
        user.setSubscriptionPlan(SubscriptionPlan.FREE);

        assertThrows(SubscriptionLimitExceededException.class, () -> watchGroupService.createGroup(user, "Test Group"));
    }

    // IMP-14: joining a group is free for everyone; only the group size limits it.
    @Test
    void joinGroup_isOpenToFreeUsers() {
        User user = new User();
        user.setId(1L);
        user.setSubscriptionPlan(SubscriptionPlan.FREE);
        WatchGroup group = WatchGroup.builder().id(10L).groupKey("group-key-123").ownerId(2L).build();
        when(groupRepository.findByGroupKey("group-key-123")).thenReturn(Optional.of(group));
        when(entitlements.groupMaxMembers(group)).thenReturn(7);

        watchGroupService.joinGroup(user, "group-key-123");

        verify(requestRepository).save(any());
    }

    // IMP-05 (D-19): the group view loads ratings, movies and former members in batches, not per movie.
    @Test
    void groupViewUsesBatchQueriesInsteadOfPerMovieLookups() {
        User me = user(1L, "me");
        User partner = user(2L, "partner");
        User formerMember = user(3L, "gone");
        WatchGroup group = WatchGroup.builder().id(10L).groupKey("key").name("G").ownerId(1L).build();
        when(groupRepository.findByGroupKey("key")).thenReturn(Optional.of(group));
        when(memberRepository.findByGroupIdAndUserId(10L, 1L))
                .thenReturn(Optional.of(WatchGroupMember.builder().groupId(10L).userId(1L).build()));
        when(memberRepository.findByGroupId(10L)).thenReturn(List.of(
                WatchGroupMember.builder().groupId(10L).userId(1L).build(),
                WatchGroupMember.builder().groupId(10L).userId(2L).build()));
        when(userRepository.findAllById(List.of(1L, 2L))).thenReturn(List.of(me, partner));
        when(groupMovieRepository.findByGroupId(10L)).thenReturn(List.of(
                WatchGroupMovie.builder().id(100L).groupId(10L).imdbId("tt1").title("One").build(),
                WatchGroupMovie.builder().id(101L).groupId(10L).imdbId("tt2").title("Two").build()));
        when(ratingRepository.findByGroupMovieIdIn(List.of(100L, 101L))).thenReturn(List.of(
                WatchGroupMovieRating.builder().groupMovieId(100L).userId(1L).rating(4.5).build(),
                WatchGroupMovieRating.builder().groupMovieId(100L).userId(3L).rating(3.0).build(),
                WatchGroupMovieRating.builder().groupMovieId(101L).userId(2L).rating(2.0).wantsToWatch(false).build()));
        when(movieRepository.findAllById(List.of("tt1", "tt2"))).thenReturn(List.of(
                Movie.builder().imdbId("tt1").title("One").imdbRating(8.1).build()));
        when(userRepository.findAllById(List.of(3L))).thenReturn(List.of(formerMember));

        WatchGroupResponse response = watchGroupService.getGroupData(me, "key");

        assertThat(response.getMovies()).hasSize(2);
        WatchGroupResponse.GroupMovieDto first = response.getMovies().get(0);
        assertThat(first.getMyRating()).isEqualTo(4.5);
        assertThat(first.getImdbRating()).isEqualTo(8.1);
        assertThat(first.getMatchedUserIds()).containsExactly(1L, 3L);
        assertThat(first.getRatings()).extracting(WatchGroupResponse.MemberRatingDto::getUsername)
                .containsExactly("me", "gone");
        WatchGroupResponse.GroupMovieDto second = response.getMovies().get(1);
        assertThat(second.getMyRating()).isNull();
        assertThat(second.getImdbRating()).isNull();
        assertThat(second.getMatchedUserIds()).isEmpty();

        verify(ratingRepository, times(1)).findByGroupMovieIdIn(any());
        verify(ratingRepository, never()).findByGroupMovieId(anyLong());
        verify(movieRepository, never()).findById(anyString());
        verify(userRepository, never()).findById(anyLong());
    }

    // IMP-05 (D-09, T-14): group ratings and statuses are validated.
    @Test
    void rateOrStatusRejectsBadRatingsAndUnknownStatuses() {
        User me = user(1L, "me");
        WatchGroup group = WatchGroup.builder().id(10L).groupKey("key").build();
        when(groupRepository.findByGroupKey("key")).thenReturn(Optional.of(group));
        when(memberRepository.findByGroupIdAndUserId(10L, 1L))
                .thenReturn(Optional.of(WatchGroupMember.builder().groupId(10L).userId(1L).build()));
        when(groupMovieRepository.findByGroupIdAndImdbId(10L, "tt1"))
                .thenReturn(Optional.of(WatchGroupMovie.builder().id(100L).imdbId("tt1").build()));
        when(ratingRepository.findByGroupMovieIdAndUserId(100L, 1L)).thenReturn(Optional.empty());

        for (Object bad : new Object[]{"NaN", 1e9, -5, 11, "x"}) {
            assertThrows(BadRequestException.class,
                    () -> watchGroupService.rateOrStatusMovie(me, "key", "tt1", Map.of("rating", bad)));
        }
        assertThrows(BadRequestException.class,
                () -> watchGroupService.rateOrStatusMovie(me, "key", "tt1", Map.of("watch_status", "BOGUS")));
        verify(ratingRepository, never()).save(any());
        verify(groupMovieRepository, never()).save(any());

        watchGroupService.rateOrStatusMovie(me, "key", "tt1", Map.of("rating", 4.5));
        verify(ratingRepository).save(any());
    }

    private static User user(Long id, String username) {
        User u = new User();
        u.setId(id);
        u.setDisplayUsername(username);
        u.setFirstName(username);
        return u;
    }
}
