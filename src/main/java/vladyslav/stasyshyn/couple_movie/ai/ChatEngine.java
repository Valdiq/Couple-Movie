package vladyslav.stasyshyn.couple_movie.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.AssistantText;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.LlmMessage;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.LlmRequest;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.LlmResult;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.ToolCall;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.ToolResult;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.ToolResults;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.UserText;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmException;
import vladyslav.stasyshyn.couple_movie.exception.AiBudgetExceededException;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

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
 * Every model call first checks the global daily budget and then records its tokens, also when the reader has left
 * or the call broke off halfway, because the provider bills those too.
 * <p>R-24: a turn ends with an answer whenever it reasonably can. A failing router or tool does not end it, a busy
 * or briefly unavailable model gets one retry, an empty answer (malformed tool call, cut off, a tool call when tools
 * are off) gets one more try as plain text on the router model, and the turn has a deadline well inside the stream
 * timeout. Causes are logged without user text or model output.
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

    private static final Logger log = LoggerFactory.getLogger(ChatEngine.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int ROUTER_HISTORY = 2;
    private static final long RETRY_DELAY_MILLIS = 700;
    /** Empty answers with these reasons are final: the provider's safety filters refused, a retry would too. */
    private static final Set<String> SAFETY_STOPS = Set.of("SAFETY", "PROHIBITED_CONTENT", "BLOCKLIST", "SPII",
            "RECITATION", "MODEL_ARMOR");

    private final LlmClient llm;
    private final ChatTools tools;
    private final SpendGuard spend;
    private final AiChatProperties props;
    private final LongSupplier nanoTime;

    public ChatEngine(LlmClient llm, ChatTools tools, SpendGuard spend, AiChatProperties props) {
        this(llm, tools, spend, props, System::nanoTime);
    }

    ChatEngine(LlmClient llm, ChatTools tools, SpendGuard spend, AiChatProperties props, LongSupplier nanoTime) {
        this.llm = llm;
        this.tools = tools;
        this.spend = spend;
        this.props = props;
        this.nanoTime = nanoTime;
    }

    /**
     * Runs one turn and sends its events to {@code sink} (tokens, cards, proposed actions; not meta/done).
     *
     * @throws AiBudgetExceededException when the daily budget runs out before or during the turn
     */
    public TurnOutcome run(TurnRequest request, Consumer<ChatEvent> sink) {
        PiiRedactor redactor = request.redactor();
        String filmLanguage = request.context() == null ? null : request.context().language();
        AnswerFilter filter = new AnswerFilter(redactor, id -> film(id, filmLanguage), sink);
        Turn turn = new Turn(nanoTime.getAsLong());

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
            log.warn("AI chat turn had no answer text: route={} finishReason={}", route, turn.lastFinishReason);
            filter.accept(request.language().empty());
            filter.finish();
        }
        return outcome(filter, route, turn);
    }

    private void answer(List<LlmMessage> messages, TurnRequest request, AnswerFilter filter,
                        Consumer<ChatEvent> sink, Turn turn) {
        String system = ChatPrompts.ANSWER + request.language().instruction();
        List<LlmMessage> question = List.copyOf(messages);
        for (int round = 0; ; round++) {
            boolean toolsAllowed = turn.toolCalls < props.maxToolCallsPerTurn()
                    && turn.tokens < props.maxTokensPerTurn()
                    && round <= props.maxToolCallsPerTurn()
                    && turn.elapsed(nanoTime) < props.maxTurnDuration().toNanos() / 2;
            // Tools stay declared once any were called, so the history's tool calls stay valid (R-24).
            boolean declare = toolsAllowed || round > 0;
            LlmResult result = call(new LlmRequest(props.chatModel(), system, messages,
                    declare ? ChatTools.SPECS : List.of(), props.maxOutputTokens(), toolsAllowed), filter::accept, turn);
            if (toolsAllowed && !result.toolCalls().isEmpty()) {
                runTools(result, messages, request, sink, turn);
                continue;
            }
            // R-24: Gemini sometimes ends a turn with nothing (malformed tool call, thinking used the whole output
            // cap, empty reply after tool results), or asks for one more tool although tools are off.
            if (result.text().isBlank() && !isSafetyStop(result.finishReason())) {
                log.warn("AI chat answer was empty, retrying as plain text: finishReason={} toolCalls={}",
                        result.finishReason(), result.toolCalls().size());
                call(new LlmRequest(props.routerModel(), system + ChatPrompts.ANSWER_NOW, plainText(question, messages),
                        List.of(), props.maxOutputTokens()), filter::accept, turn);
            }
            return;
        }
    }

    /** The question with the tool results as plain text: no tool declarations or calls that invite another one. */
    private static List<LlmMessage> plainText(List<LlmMessage> question, List<LlmMessage> messages) {
        List<ToolResult> results = messages.stream().filter(ToolResults.class::isInstance).map(ToolResults.class::cast)
                .flatMap(r -> r.results().stream()).toList();
        List<LlmMessage> out = new ArrayList<>(question);
        UserText current = (UserText) out.removeLast();
        out.add(new UserText(current.text() + ChatPrompts.wrapToolResults(results)));
        return out;
    }

    private void runTools(LlmResult result, List<LlmMessage> messages, TurnRequest request,
                          Consumer<ChatEvent> sink, Turn turn) {
        PiiRedactor redactor = request.redactor();
        messages.add(new AssistantText(result.text(), result.toolCalls()));
        List<ToolResult> results = new ArrayList<>();
        for (ToolCall call : result.toolCalls()) {
            if (turn.toolCalls >= props.maxToolCallsPerTurn()) {
                results.add(new ToolResult(call.id(), call.name(),
                        "{\"error\":\"Tool call limit for this message reached. Answer now with what you have.\"}"));
                continue;
            }
            turn.toolCalls++;
            ChatTools.ToolOutcome outcome = execute(call, request.context());
            if (outcome.action() != null) {
                turn.actions.add(outcome.action());
                sink.accept(new ChatEvent.Action(outcome.action()));
            }
            results.add(new ToolResult(call.id(), call.name(), redactor.redact(bounded(outcome.json()))));
        }
        messages.add(new ToolResults(results));
    }

    /** R-24: a tool that throws becomes an error result the model can work around, not a failed turn. */
    private ChatTools.ToolOutcome execute(ToolCall call, ChatTools.TurnContext context) {
        try {
            return tools.execute(call, context);
        } catch (RuntimeException e) {
            log.warn("AI chat tool {} failed: {}", call.name(), safeCause(e));
            return ChatTools.ToolOutcome.of("{\"error\":\"This tool is not working right now. Answer with what you have.\"}");
        }
    }

    /** A catalogue lookup that fails only drops the card and link; the answer text stays (R-24). */
    private Optional<ChatEvent.FilmCard> film(String imdbId, String language) {
        try {
            return tools.film(imdbId, language);
        } catch (RuntimeException e) {
            log.warn("AI chat film card lookup failed: {}", safeCause(e));
            return Optional.empty();
        }
    }

    private Route route(List<LlmMessage> history, UserText current, Turn turn) {
        List<LlmMessage> recent = new ArrayList<>(history.subList(Math.max(0, history.size() - ROUTER_HISTORY), history.size()));
        recent.add(current);
        String word;
        try {
            word = call(new LlmRequest(props.routerModel(), ChatPrompts.ROUTER, recent, List.of(),
                    props.routerMaxOutputTokens()), null, turn).text().toUpperCase(Locale.ROOT).replaceAll("[^A-Z]", "");
        } catch (AiBudgetExceededException e) {
            throw e;
        } catch (RuntimeException e) {
            // R-24: the router only saves money; when it fails the answer model takes the message.
            log.warn("AI chat router failed, using the answer model: {}", safeCause(e));
            return Route.FILMS;
        }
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
        if (turn.elapsed(nanoTime) > props.maxTurnDuration().toNanos()) {
            throw new LlmException(LlmException.Kind.TIMEOUT, "turn deadline", null);
        }
        if (!spend.hasBudget()) {
            throw new AiBudgetExceededException();
        }
        StringBuilder streamed = new StringBuilder();
        // Set when the reader left (or the text could not be passed on). The call still runs to its end: that is how
        // the real token count arrives, and the provider generates the whole answer anyway.
        RuntimeException[] undelivered = {null};
        Consumer<String> tracked = onText == null ? null : text -> {
            streamed.append(text);
            if (undelivered[0] == null) {
                try {
                    onText.accept(text);
                } catch (RuntimeException e) {
                    undelivered[0] = e;
                }
            }
        };
        LlmResult result;
        try {
            result = llm.generate(request, tracked);
        } catch (LlmException e) {
            // One retry for a busy or briefly unavailable model, but never after text reached the user or past the deadline.
            if (!e.retryable() || !streamed.isEmpty() || turn.elapsed(nanoTime) > props.maxTurnDuration().toNanos()) {
                recordBroken(request, streamed, e, turn);
                throw undelivered[0] != null ? undelivered[0] : e;
            }
            log.warn("AI chat model call failed, retrying once: {}", e.getMessage());
            pause();
            try {
                result = llm.generate(request, tracked);
            } catch (LlmException again) {
                recordBroken(request, streamed, again, turn);
                throw undelivered[0] != null ? undelivered[0] : again;
            }
        }
        turn.lastFinishReason = result.finishReason();
        if (result.finishReason() != null && !"STOP".equals(result.finishReason())) {
            log.info("AI chat model call stopped: model={} finishReason={} toolCalls={} textChars={}", request.model(),
                    result.finishReason(), result.toolCalls().size(), result.text().length());
        }
        boolean reported = result.inputTokens() + result.outputTokens() > 0;
        long input = reported ? result.inputTokens() : estimateTokens(request);
        long output = reported ? result.outputTokens() : estimateTokens(result.text()) + 20L * result.toolCalls().size();
        turn.tokens += input + output;
        spend.record(request.model(), input, output);
        if (undelivered[0] != null) {
            throw undelivered[0];
        }
        return result;
    }

    /** A call that failed after it started to answer, or ran out of time, was still worked on: count the estimate. */
    private void recordBroken(LlmRequest request, CharSequence streamed, LlmException e, Turn turn) {
        if (streamed.isEmpty() && e.kind() != LlmException.Kind.TIMEOUT) {
            return;
        }
        long input = estimateTokens(request);
        long output = estimateTokens(streamed.toString());
        turn.tokens += input + output;
        spend.record(request.model(), input, output);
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

    private static boolean isSafetyStop(String finishReason) {
        return finishReason != null && (SAFETY_STOPS.contains(finishReason) || finishReason.startsWith("BLOCKED_PROMPT"));
    }

    private static void pause() {
        try {
            Thread.sleep(RETRY_DELAY_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException(LlmException.Kind.TIMEOUT, "interrupted", e);
        }
    }

    /**
     * R-24: exception types and the first app frame, never messages (they can carry user text or model output).
     */
    static String safeCause(Throwable e) {
        StringBuilder out = new StringBuilder();
        for (Throwable t = e; t != null && out.length() < 300; t = t.getCause()) {
            if (!out.isEmpty()) {
                out.append(" <- ");
            }
            out.append(t.getClass().getSimpleName());
            if (t instanceof LlmException llmException) {
                out.append('[').append(llmException.getMessage()).append(']');
            }
            if (t.getCause() == t) {
                break;
            }
        }
        for (StackTraceElement frame : e.getStackTrace()) {
            if (frame.getClassName().startsWith("vladyslav.")) {
                out.append(" at ").append(frame.getFileName()).append(':').append(frame.getLineNumber());
                break;
            }
        }
        return out.toString();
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
        final long startedNanos;
        int toolCalls;
        long tokens;
        String lastFinishReason;
        final List<ChatEvent.ProposedAction> actions = new ArrayList<>();

        Turn(long startedNanos) {
            this.startedNanos = startedNanos;
        }

        long elapsed(LongSupplier nanoTime) {
            return nanoTime.getAsLong() - startedNanos;
        }
    }
}
