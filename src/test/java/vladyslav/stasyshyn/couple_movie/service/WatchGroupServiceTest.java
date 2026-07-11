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

import static org.junit.jupiter.api.Assertions.assertThrows;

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

    @InjectMocks
    private WatchGroupService watchGroupService;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    void createGroup_throwsException_whenUserIsFree() {
        User user = new User();
        user.setId(1L);
        user.setSubscriptionPlan(SubscriptionPlan.FREE);

        assertThrows(SubscriptionLimitExceededException.class, () -> watchGroupService.createGroup(user, "Test Group"));
    }

    @Test
    void joinGroup_throwsException_whenUserIsFree() {
        User user = new User();
        user.setId(1L);
        user.setSubscriptionPlan(SubscriptionPlan.FREE);

        assertThrows(SubscriptionLimitExceededException.class, () -> watchGroupService.joinGroup(user, "group-key-123"));
    }
}
