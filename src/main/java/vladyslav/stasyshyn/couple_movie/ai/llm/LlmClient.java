package vladyslav.stasyshyn.couple_movie.ai.llm;

import java.util.List;
import java.util.function.Consumer;

/**
 * IMP-16: the only door to a language model. The chat engine never sees Spring AI or Vertex types, so the
 * CI quality checks can run the same engine against a deterministic fake (tests) or live Vertex (manual run).
 * Tools are executed by the engine itself, never inside the client, so every call is counted and capped.
 */
public interface LlmClient {

    /**
     * Runs one model call.
     *
     * @param onText receives answer text as it streams; {@code null} for a plain (non-streaming) call
     * @return the whole answer text, any tool calls the model asked for, and token usage when the API reports it
     * @throws LlmException when the provider call fails
     */
    LlmResult generate(LlmRequest request, Consumer<String> onText);

    /**
     * One model call: which model, the system prompt, the conversation so far and the tools it may call.
     *
     * @param toolCallsAllowed R-24: false keeps the tools declared (earlier tool calls in {@code messages} stay
     *                         valid) but tells the model it must answer in text now
     */
    record LlmRequest(String model, String system, List<LlmMessage> messages, List<ToolSpec> tools, int maxOutputTokens,
                      boolean toolCallsAllowed) {
        public LlmRequest {
            messages = List.copyOf(messages);
            tools = tools == null ? List.of() : List.copyOf(tools);
        }

        public LlmRequest(String model, String system, List<LlmMessage> messages, List<ToolSpec> tools, int maxOutputTokens) {
            this(model, system, messages, tools, maxOutputTokens, true);
        }
    }

    /** A message in the model conversation. */
    sealed interface LlmMessage permits UserText, AssistantText, ToolResults {
    }

    record UserText(String text) implements LlmMessage {
    }

    record AssistantText(String text, List<ToolCall> toolCalls) implements LlmMessage {
        public AssistantText {
            toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
        }
    }

    record ToolResults(List<ToolResult> results) implements LlmMessage {
        public ToolResults {
            results = List.copyOf(results);
        }
    }

    /**
     * @param signature opaque Gemini "thought signature" of this call (base64), sent back unchanged with the
     *                  next request of the same turn; {@code null} when the model gave none
     */
    record ToolCall(String id, String name, String argumentsJson, String signature) {
        public ToolCall(String id, String name, String argumentsJson) {
            this(id, name, argumentsJson, null);
        }
    }

    record ToolResult(String id, String name, String json) {
    }

    /** A tool the model may call: name, description and a JSON schema for its arguments. */
    record ToolSpec(String name, String description, String jsonSchema) {
    }

    /**
     * Token counts are 0 when the API did not report them; callers then estimate.
     *
     * @param finishReason R-24: why the model stopped ("STOP", "MAX_TOKENS", "SAFETY", "MALFORMED_FUNCTION_CALL",
     *                     "BLOCKED_PROMPT_..."), or null when unknown
     */
    record LlmResult(String text, List<ToolCall> toolCalls, int inputTokens, int outputTokens, String finishReason) {
        public LlmResult {
            text = text == null ? "" : text;
            toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
        }

        public LlmResult(String text, List<ToolCall> toolCalls, int inputTokens, int outputTokens) {
            this(text, toolCalls, inputTokens, outputTokens, null);
        }
    }
}
