package vladyslav.stasyshyn.couple_movie.ai;

import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Deterministic fake model for tests and the CI quality checks: answers come from a script, text streams in
 * small chunks (so the answer filter sees links and placeholders split across chunks), and every request is kept
 * for assertions. An empty script answers "FILMS" to the router and a fixed sentence otherwise.
 */
public class ScriptedLlm implements LlmClient {

    private static final LlmResult FAIL = new LlmResult("", List.of(), 0, 0);

    private final Deque<LlmResult> script = new ArrayDeque<>();
    private final Map<LlmResult, RuntimeException> failures = new IdentityHashMap<>();
    private final List<LlmRequest> requests = Collections.synchronizedList(new ArrayList<>());
    private final int chunkSize;

    public ScriptedLlm() {
        this(3);
    }

    public ScriptedLlm(int chunkSize) {
        this.chunkSize = chunkSize;
    }

    public ScriptedLlm text(String text) {
        script.add(new LlmResult(text, List.of(), 0, 0));
        return this;
    }

    public ScriptedLlm calls(ToolCall... calls) {
        script.add(new LlmResult("", List.of(calls), 0, 0));
        return this;
    }

    public ScriptedLlm result(LlmResult result) {
        script.add(result);
        return this;
    }

    /** The next call throws, like a model outage. */
    public ScriptedLlm fail() {
        script.add(FAIL);
        return this;
    }

    /** R-24: the next call throws {@code error}, such as an {@code LlmException} of a given kind. */
    public ScriptedLlm fail(RuntimeException error) {
        LlmResult marker = new LlmResult("", List.of(), 0, 0);
        failures.put(marker, error);
        script.add(marker);
        return this;
    }

    public synchronized void reset() {
        failures.clear();
        script.clear();
        requests.clear();
    }

    public List<LlmRequest> requests() {
        return List.copyOf(requests);
    }

    @Override
    public synchronized LlmResult generate(LlmRequest request, Consumer<String> onText) {
        requests.add(request);
        LlmResult next = script.poll();
        if (next == FAIL) {
            throw new IllegalStateException("model unavailable");
        }
        if (next != null && failures.containsKey(next)) {
            throw failures.remove(next);
        }
        if (next == null) {
            next = new LlmResult(request.system().contains("You sort messages") ? "FILMS" : "Here is an idea.", List.of(), 0, 0);
        }
        if (onText != null) {
            String t = next.text();
            for (int i = 0; i < t.length(); i += chunkSize) {
                onText.accept(t.substring(i, Math.min(t.length(), i + chunkSize)));
            }
        }
        return next;
    }
}
