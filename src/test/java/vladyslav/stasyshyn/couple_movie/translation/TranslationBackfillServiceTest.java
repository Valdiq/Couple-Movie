package vladyslav.stasyshyn.couple_movie.translation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import vladyslav.stasyshyn.couple_movie.ai.SpendGuard;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient;
import vladyslav.stasyshyn.couple_movie.translation.MovieTranslationRepository.AiGap;
import vladyslav.stasyshyn.couple_movie.translation.TranslationBackfillService.RunRequest;
import vladyslav.stasyshyn.couple_movie.translation.TranslationBackfillService.RunResult;
import vladyslav.stasyshyn.couple_movie.translation.TranslationBackfillService.RunStats;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** F-13: the AI gap fill stops at the run budget, at the daily budget, and does nothing when AI is off. */
class TranslationBackfillServiceTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final MovieTranslationRepository repo = mock(MovieTranslationRepository.class);
    private final TmdbTranslationClient tmdb = mock(TmdbTranslationClient.class);
    private final SpendGuard spend = mock(SpendGuard.class);
    private final AtomicInteger modelCalls = new AtomicInteger();
    private final AtomicInteger gapSeq = new AtomicInteger();

    /** Answers every plot it is sent, reporting 600 tokens per call. */
    private final LlmClient fakeModel = (request, onText) -> {
        modelCalls.incrementAndGet();
        try {
            StringBuilder items = new StringBuilder();
            for (JsonNode n : JSON.readTree(((LlmClient.UserText) request.messages().get(0)).text())) {
                items.append(items.isEmpty() ? "" : ",")
                        .append("{\"id\":\"").append(n.path("id").asText()).append("\",\"plot\":\"Fabuła.\"}");
            }
            return new LlmClient.LlmResult("{\"items\":[" + items + "]}", List.of(), 400, 200);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    };

    @BeforeEach
    void endlessGaps() {
        when(repo.pendingTmdb(anyInt(), anyInt())).thenReturn(List.of());
        when(repo.aiGapSize(anyString(), anyInt())).thenReturn(new long[]{1000, 100_000});
        when(repo.aiGaps(anyString(), anyInt(), anyInt(), any())).thenAnswer(inv -> {
            int n = inv.getArgument(1);
            List<AiGap> out = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                int id = gapSeq.incrementAndGet();
                out.add(new AiGap("tt" + id, "Film " + id, "A plot."));
            }
            return out;
        });
        when(spend.hasBudget(0.5)).thenReturn(true);
    }

    private static TranslationProperties props(boolean aiEnabled, long runBudget) {
        return new TranslationProperties("http://127.0.0.1:9", 40, Duration.ofSeconds(10), 3, 100, aiEnabled,
                "flash-lite", 2, 4096, runBudget, 0.5, 0.10, 0.40);
    }

    @SuppressWarnings("unchecked")
    private TranslationBackfillService service(TranslationProperties props) {
        ObjectProvider<LlmClient> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(fakeModel);
        when(provider.getObject()).thenReturn(fakeModel);
        return new TranslationBackfillService(repo, tmdb, props, provider, spend, JSON);
    }

    private RunResult run(TranslationProperties props) {
        RunStats stats = new RunStats(new RunRequest(List.of("pl"), 1000, true));
        service(props).run(stats, () -> false);
        return stats.snapshot(props);
    }

    @Test
    void stopsAtTheRunTokenBudgetAndCountsTheSpend() {
        RunResult r = run(props(true, 1000));

        assertThat(modelCalls).hasValue(2); // 600, then 1200 >= 1000
        assertThat(r.stopReason()).isEqualTo("AI run token budget reached");
        assertThat(r.aiPlots()).isEqualTo(4);
        assertThat(r.aiTokens()).isEqualTo(1200);
        assertThat(r.aiSpentUsd()).isCloseTo(2 * (400 * 0.10 + 200 * 0.40) / 1_000_000d, org.assertj.core.data.Offset.offset(1e-12));
        assertThat(r.aiEstimatedUsd()).isPositive();
        assertThat(r.complete()).isFalse();
        verify(spend, times(2)).record(props(true, 1000).aiModel(), 400, 200);
        verify(repo, times(4)).saveAiOverview(anyString(), eq("pl"), eq("Fabuła."));
    }

    @Test
    void stopsWhenTheDailyBudgetIsUsedUp() {
        when(spend.hasBudget(0.5)).thenReturn(true, false);

        RunResult r = run(props(true, 10_000_000));

        assertThat(modelCalls).hasValue(1);
        assertThat(r.stopReason()).isEqualTo("daily AI budget reached");
    }

    @Test
    void doesNotCallTheModelWhenAiIsOff() {
        RunResult r = run(props(false, 10_000_000));

        assertThat(modelCalls).hasValue(0);
        assertThat(r.stopReason()).contains("AI is disabled");
        verify(spend, never()).record(anyString(), anyLong(), anyLong());
    }

    @Test
    void anAdminStopEndsTheRun() {
        TranslationProperties p = props(true, 10_000_000);
        RunStats stats = new RunStats(new RunRequest(List.of("pl"), 1000, true));
        AtomicInteger checks = new AtomicInteger();
        service(p).run(stats, () -> checks.incrementAndGet() > 3);

        assertThat(stats.snapshot(p).stopReason()).isEqualTo("stopped by an admin");
        assertThat(modelCalls.get()).isLessThanOrEqualTo(3);
    }
}
