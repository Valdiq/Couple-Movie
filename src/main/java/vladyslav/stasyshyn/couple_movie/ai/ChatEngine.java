package vladyslav.stasyshyn.couple_movie.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.AssistantText;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.LlmMessage;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.LlmRequest;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.LlmResult;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.ToolCall;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.ToolResult;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.ToolResults;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.UserText;
import vladyslav.stasyshyn.couple_movie.exception.AiBudgetExceededException;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * IMP-16: one chat turn, from the user's message to a cleaned, streamed answer.
 * <ol>
 *   <li>Personal data in the message and history becomes placeholders ({@link PiiRedactor}).</li>
 *   <li>Obvious injection attempts get a fixed reply, no model call ({@link InjectionGuard}).</li>
 *   <li>The router model sorts the message: films, small talk (answered by the router model) or off-topic
 *       (fixed polite refusal).</li>
 *   <li>Film questions go to the answer model with tools; the engine runs the tools, capped per turn by
 *       tool calls and estimated tokens, then forces a final answer without tools.</li>
 *   <li>The answer streams through {@link AnswerFilter}: names restored, films checked against the catalogue.</li>
 * </ol>
 * Every model call first checks the global daily budget and then records its tokens.
 * Plain class (no Spring), so the CI quality checks run it with a fake or a live model.
 */
public class ChatEngine {

    public enum Route { FILMS, SMALL_TALK, OFF_TOPIC, BLOCKED }

    /** An earlier message of the conversation, as stored (names in clear text). */
    public record HistoryMessage(boolean fromUser, String content) {
    }

    /** @param language P5.2: the user's interface language; replies and fixed texts use it. */
    public record TurnRequest(String message, List<HistoryMessage> history, PiiRedactor redactor,
                              ChatTools.TurnContext context, ReplyLanguage language) {
        public TurnRequest(String message, List<HistoryMessage> history, PiiRedactor redactor,
                           ChatTools.TurnContext context) {
            this(message, history, redactor, context, ReplyLanguage.ENGLISH);
        }

        public TurnRequest {
            language = language == null ? ReplyLanguage.ENGLISH : language;
        }
    }

    public record TurnOutcome(String answer, Route route, List<ChatEvent.FilmCard> cards,
                              List<ChatEvent.ProposedAction> actions, int toolCalls, long tokens, List<String> droppedFilmIds) {
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int ROUTER_HISTORY = 2;

    private final LlmClient llm;
    private final ChatTools tools;
    private final SpendGuard spend;
    private final AiChatProperties props;

    public ChatEngine(LlmClient llm, ChatTools tools, SpendGuard spend, AiChatProperties props) {
        this.llm = llm;
        this.tools = tools;
        this.spend = spend;
        this.props = props;
    }

    /**
     * Runs one turn and sends its events to {@code sink} (tokens, cards, proposed actions; not meta/done).
     *
     * @throws AiBudgetExceededException when the daily budget runs out before or during the turn
     */
    public TurnOutcome run(TurnRequest request, Consumer<ChatEvent> sink) {
        PiiRedactor redactor = request.redactor();
        String filmLanguage = request.context() == null ? null : request.context().language();
        AnswerFilter filter = new AnswerFilter(redactor, id -> tools.film(id, filmLanguage), sink);
        Turn turn = new Turn();

        if (InjectionGuard.looksLikeInjection(request.message())) {
            return fixed(filter, request.language().blocked(), Route.BLOCKED, turn);
        }
        List<LlmMessage> history = history(request.history(), redactor);
        UserText current = new UserText(ChatPrompts.wrapUser(redactor.redact(request.message())));

        Route route = route(history, current, turn);
        if (route == Route.OFF_TOPIC) {
            return fixed(filter, request.language().offTopic(), route, turn);
        }
        List<LlmMessage> messages = new ArrayList<>(history);
        messages.add(current);
        if (route == Route.SMALL_TALK) {
            call(new LlmRequest(props.routerModel(), ChatPrompts.SMALL_TALK + request.language().instruction(), messages, List.of(),
                    props.routerMaxOutputTokens()), filter::accept, turn);
        } else {
            answer(messages, request, filter, sink, turn);
        }
        filter.finish();
        if (filter.text().isBlank()) {
            filter.accept(request.language().empty());
            filter.finish();
        }
        return outcome(filter, route, turn);
    }

    private void answer(List<LlmMessage> messages, TurnRequest request, AnswerFilter filter,
                        Consumer<ChatEvent> sink, Turn turn) {
        PiiRedactor redactor = request.redactor();
        for (int round = 0; ; round++) {
            boolean toolsAllowed = turn.toolCalls < props.maxToolCallsPerTurn()
                    && turn.tokens < props.maxTokensPerTurn()
                    && round <= props.maxToolCallsPerTurn();
            LlmResult result = call(new LlmRequest(props.chatModel(), ChatPrompts.ANSWER + request.language().instruction(), messages,
                    toolsAllowed ? ChatTools.SPECS : List.of(), props.maxOutputTokens()), filter::accept, turn);
            if (result.toolCalls().isEmpty() || !toolsAllowed) {
                return;
            }
            messages.add(new AssistantText(result.text(), result.toolCalls()));
            List<ToolResult> results = new ArrayList<>();
            for (ToolCall call : result.toolCalls()) {
                if (turn.toolCalls >= props.maxToolCallsPerTurn()) {
                    results.add(new ToolResult(call.id(), call.name(),
                            "{\"error\":\"Tool call limit for this message reached. Answer now with what you have.\"}"));
                    continue;
                }
                turn.toolCalls++;
                ChatTools.ToolOutcome outcome = tools.execute(call, request.context());
                if (outcome.action() != null) {
                    turn.actions.add(outcome.action());
                    sink.accept(new ChatEvent.Action(outcome.action()));
                }
                results.add(new ToolResult(call.id(), call.name(), redactor.redact(bounded(outcome.json()))));
            }
            messages.add(new ToolResults(results));
        }
    }

    private Route route(List<LlmMessage> history, UserText current, Turn turn) {
        List<LlmMessage> recent = new ArrayList<>(history.subList(Math.max(0, history.size() - ROUTER_HISTORY), history.size()));
        recent.add(current);
        String word = call(new LlmRequest(props.routerModel(), ChatPrompts.ROUTER, recent, List.of(),
                props.routerMaxOutputTokens()), null, turn).text().toUpperCase(Locale.ROOT).replaceAll("[^A-Z]", "");
        if (word.startsWith("OFFTOPIC")) {
            return Route.OFF_TOPIC;
        }
        if (word.startsWith("SMALLTALK")) {
            return Route.SMALL_TALK;
        }
        // Unclear answers go to the answer model, which has its own scope rules.
        return Route.FILMS;
    }

    private LlmResult call(LlmRequest request, Consumer<String> onText, Turn turn) {
        if (!spend.hasBudget()) {
            throw new AiBudgetExceededException();
        }
        LlmResult result = llm.generate(request, onText);
        long tokens = result.inputTokens() + result.outputTokens() > 0
                ? (long) result.inputTokens() + result.outputTokens()
                : estimateTokens(request) + estimateTokens(result.text()) + 20L * result.toolCalls().size();
        turn.tokens += tokens;
        spend.record(tokens);
        return result;
    }

    private List<LlmMessage> history(List<HistoryMessage> stored, PiiRedactor redactor) {
        List<HistoryMessage> recent = stored.subList(Math.max(0, stored.size() - props.historyMessages()), stored.size());
        List<LlmMessage> out = new ArrayList<>();
        for (HistoryMessage m : recent) {
            String text = redactor.redact(m.content());
            out.add(m.fromUser() ? new UserText(ChatPrompts.wrapUser(text)) : new AssistantText(text, List.of()));
        }
        return out;
    }

    private String bounded(String json) {
        if (json.length() <= props.toolResultMaxChars()) {
            return json;
        }
        try {
            return JSON.writeValueAsString(Map.of("truncated", true, "partial", json.substring(0, props.toolResultMaxChars())));
        } catch (JsonProcessingException e) {
            return "{\"error\":\"result too long\"}";
        }
    }

    private static TurnOutcome fixed(AnswerFilter filter, String reply, Route route, Turn turn) {
        filter.accept(reply);
        filter.finish();
        return outcome(filter, route, turn);
    }

    private static TurnOutcome outcome(AnswerFilter filter, Route route, Turn turn) {
        return new TurnOutcome(filter.text(), route, filter.cards(), List.copyOf(turn.actions), turn.toolCalls,
                turn.tokens, filter.droppedFilmIds());
    }

    /** About four characters per token. */
    static long estimateTokens(String text) {
        return text == null ? 0 : (text.length() + 3) / 4;
    }

    static long estimateTokens(LlmRequest request) {
        long chars = request.system().length();
        for (LlmMessage m : request.messages()) {
            chars += switch (m) {
                case UserText u -> u.text().length();
                case AssistantText a -> a.text().length() + a.toolCalls().stream().mapToInt(c -> c.argumentsJson().length() + c.name().length()).sum();
                case ToolResults r -> r.results().stream().mapToInt(x -> x.json().length()).sum();
            };
        }
        chars += request.tools().stream().mapToInt(t -> t.description().length() + t.jsonSchema().length()).sum();
        return (chars + 3) / 4;
    }

    private static final class Turn {
        int toolCalls;
        long tokens;
        final List<ChatEvent.ProposedAction> actions = new ArrayList<>();
    }
}
