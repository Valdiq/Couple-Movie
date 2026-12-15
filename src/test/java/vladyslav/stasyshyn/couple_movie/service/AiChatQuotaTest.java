package vladyslav.stasyshyn.couple_movie.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.SubscriptionLimitExceededException;
import vladyslav.stasyshyn.couple_movie.limits.PlanUsageService;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.repository.CoupleMovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserFavoriteRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** IMP-08: free users get a weekly AI chat allowance; a failed AI call gives the message back. */
class AiChatQuotaTest {

    private final VectorStore vectorStore = mock(VectorStore.class);
    private final PlanUsageService usage = mock(PlanUsageService.class);
    private AiChatService service;

    @BeforeEach
    void setUp() {
        ChatClient.Builder builder = mock(ChatClient.Builder.class);
        when(builder.build()).thenReturn(mock(ChatClient.class));
        service = new AiChatService(vectorStore, mock(MovieRepository.class), mock(UserFavoriteRepository.class),
                mock(CoupleMovieRepository.class), mock(UserRepository.class), usage, builder);
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenThrow(new IllegalStateException("AI down"));
    }

    private static User user(SubscriptionPlan plan) {
        User u = new User();
        u.setId(5L);
        u.setSubscriptionPlan(plan);
        return u;
    }

    @Test
    void usedUpFreeAllowanceIsAClearLimitError() {
        when(usage.tryConsumeAiChat(5L)).thenReturn(false);
        assertThatThrownBy(() -> service.processChatRequest("hi", user(SubscriptionPlan.FREE)))
                .isInstanceOf(SubscriptionLimitExceededException.class)
                .hasMessageContaining("Monday");
        verifyNoInteractions(vectorStore);
    }

    @Test
    void freeMessageIsRefundedWhenTheAiCallFails() {
        when(usage.tryConsumeAiChat(5L)).thenReturn(true);
        assertThat(service.processChatRequest("hi", user(SubscriptionPlan.FREE)).getStatusCode().value()).isEqualTo(503);
        verify(usage).refundAiChat(5L);
    }

    @Test
    void paidUsersAndEmptyMessagesAreNotCounted() {
        assertThat(service.processChatRequest("hi", user(SubscriptionPlan.PRO)).getStatusCode().value()).isEqualTo(503);
        assertThat(service.processChatRequest("  ", user(SubscriptionPlan.FREE)).getStatusCode().value()).isEqualTo(400);
        verify(usage, never()).tryConsumeAiChat(any());
        verify(usage, never()).refundAiChat(any());
    }
}
