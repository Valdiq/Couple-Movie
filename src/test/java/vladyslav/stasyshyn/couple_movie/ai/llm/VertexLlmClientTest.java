package vladyslav.stasyshyn.couple_movie.ai.llm;

import com.google.api.gax.grpc.GrpcStatusCode;
import com.google.api.gax.rpc.ApiExceptionFactory;
import com.google.cloud.vertexai.api.Candidate;
import com.google.cloud.vertexai.api.Content;
import com.google.cloud.vertexai.api.FunctionCall;
import com.google.cloud.vertexai.api.FunctionCallingConfig;
import com.google.cloud.vertexai.api.GenerateContentRequest;
import com.google.cloud.vertexai.api.GenerateContentResponse;
import com.google.cloud.vertexai.api.Part;
import com.google.protobuf.ByteString;
import io.grpc.Status;
import org.junit.jupiter.api.Test;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.AssistantText;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.LlmRequest;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.LlmResult;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.ToolCall;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.ToolResult;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.ToolResults;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.ToolSpec;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.UserText;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** IMP-16: request mapping and streamed responses of the Vertex client, without a network call. */
class VertexLlmClientTest {

    private static final String PREFIX = "projects/p/locations/eu/publishers/google/models/";
    private static final String SIGNATURE = Base64.getEncoder().encodeToString(new byte[]{1, 2, 3});

    private static GenerateContentResponse chunk(Part... parts) {
        return GenerateContentResponse.newBuilder()
                .addCandidates(Candidate.newBuilder().setContent(Content.newBuilder().setRole("model").addAllParts(List.of(parts))))
                .build();
    }

    @Test
    void buildsTheRequestWithToolsSignaturesAndToolResults() {
        AtomicReference<GenerateContentRequest> sent = new AtomicReference<>();
        VertexLlmClient client = new VertexLlmClient(r -> {
            sent.set(r);
            return chunk(Part.newBuilder().setText("ok").build());
        }, r -> List.of(), PREFIX);
        LlmResult result = client.generate(new LlmRequest("gemini-x", "SYS", List.of(
                new UserText("hi"),
                new AssistantText("thinking", List.of(new ToolCall("1", "search_catalogue", "{\"query\":\"q\"}", SIGNATURE))),
                new ToolResults(List.of(new ToolResult("1", "search_catalogue", "{\"films\":[]}")))),
                List.of(new ToolSpec("search_catalogue", "d", "{\"type\":\"object\",\"properties\":{}}")), 123), null);

        assertThat(result.text()).isEqualTo("ok");
        GenerateContentRequest r = sent.get();
        assertThat(r.getModel()).isEqualTo(PREFIX + "gemini-x");
        assertThat(r.getSystemInstruction().getParts(0).getText()).isEqualTo("SYS");
        assertThat(r.getGenerationConfig().getMaxOutputTokens()).isEqualTo(123);
        assertThat(r.getContentsList()).extracting(Content::getRole).containsExactly("user", "model", "user");
        Part call = r.getContents(1).getParts(1);
        assertThat(call.getFunctionCall().getArgs().getFieldsOrThrow("query").getStringValue()).isEqualTo("q");
        assertThat(call.getThoughtSignature().toByteArray()).containsExactly(1, 2, 3);
        assertThat(r.getContents(2).getParts(0).getFunctionResponse().getName()).isEqualTo("search_catalogue");
        assertThat(r.getTools(0).getFunctionDeclarations(0).getParametersJsonSchema().getStructValue()
                .getFieldsOrThrow("type").getStringValue()).isEqualTo("object");
    }

    @Test
    void streamsTextSkipsThoughtsAndKeepsCallsWithSignatures() {
        GenerateContentResponse first = chunk(Part.newBuilder().setText("secret thought").setThought(true).build(),
                Part.newBuilder().setText("Hel").build());
        GenerateContentResponse second = chunk(Part.newBuilder().setText("lo").build(),
                Part.newBuilder().setFunctionCall(FunctionCall.newBuilder().setName("our_history"))
                        .setThoughtSignature(ByteString.copyFrom(new byte[]{1, 2, 3})).build())
                .toBuilder().setUsageMetadata(GenerateContentResponse.UsageMetadata.newBuilder()
                        .setPromptTokenCount(40).setCandidatesTokenCount(5).setThoughtsTokenCount(7)).build();
        VertexLlmClient client = new VertexLlmClient(r -> null, r -> List.of(first, second, GenerateContentResponse.getDefaultInstance()), PREFIX);
        List<String> streamed = new ArrayList<>();
        LlmResult result = client.generate(new LlmRequest("m", "s", List.of(new UserText("x")), List.of(), 10), streamed::add);

        assertThat(streamed).containsExactly("Hel", "lo");
        assertThat(result.text()).isEqualTo("Hello");
        assertThat(result.toolCalls()).containsExactly(new ToolCall("call_1", "our_history", "{}", SIGNATURE));
        assertThat(result.inputTokens()).isEqualTo(40);
        assertThat(result.outputTokens()).isEqualTo(12);
    }

    @Test
    void aFinalAnswerKeepsToolsDeclaredButForbidsCalls() {
        AtomicReference<GenerateContentRequest> sent = new AtomicReference<>();
        VertexLlmClient client = new VertexLlmClient(r -> {
            sent.set(r);
            return chunk(Part.newBuilder().setText("ok").build());
        }, r -> List.of(), PREFIX);
        List<ToolSpec> tools = List.of(new ToolSpec("t", "d", "{\"type\":\"object\",\"properties\":{}}"));

        client.generate(new LlmRequest("m", "s", List.of(new UserText("x")), tools, 10, false), null);
        assertThat(sent.get().getToolsCount()).isEqualTo(1);
        assertThat(sent.get().getToolConfig().getFunctionCallingConfig().getMode()).isEqualTo(FunctionCallingConfig.Mode.NONE);

        client.generate(new LlmRequest("m", "s", List.of(new UserText("x")), tools, 10), null);
        assertThat(sent.get().hasToolConfig()).isFalse();
    }

    @Test
    void reportsWhyTheModelStopped() {
        GenerateContentResponse cutOff = GenerateContentResponse.newBuilder()
                .addCandidates(Candidate.newBuilder().setFinishReason(Candidate.FinishReason.MAX_TOKENS)).build();
        assertThat(new VertexLlmClient(r -> cutOff, r -> List.of(), PREFIX)
                .generate(new LlmRequest("m", "s", List.of(new UserText("x")), List.of(), 10), null).finishReason())
                .isEqualTo("MAX_TOKENS");

        GenerateContentResponse blocked = GenerateContentResponse.newBuilder()
                .setPromptFeedback(GenerateContentResponse.PromptFeedback.newBuilder()
                        .setBlockReason(GenerateContentResponse.PromptFeedback.BlockedReason.SAFETY)).build();
        LlmResult result = new VertexLlmClient(r -> null, r -> List.of(blocked), PREFIX)
                .generate(new LlmRequest("m", "s", List.of(new UserText("x")), List.of(), 10), t -> { });
        assertThat(result.text()).isEmpty();
        assertThat(result.finishReason()).isEqualTo("BLOCKED_PROMPT_SAFETY");
    }

    @Test
    void sortsProviderFailures() {
        assertThat(kind(Status.Code.RESOURCE_EXHAUSTED)).isEqualTo(LlmException.Kind.BUSY);
        assertThat(kind(Status.Code.UNAVAILABLE)).isEqualTo(LlmException.Kind.UNAVAILABLE);
        assertThat(kind(Status.Code.DEADLINE_EXCEEDED)).isEqualTo(LlmException.Kind.TIMEOUT);
        assertThat(kind(Status.Code.INVALID_ARGUMENT)).isEqualTo(LlmException.Kind.REJECTED);
    }

    private static LlmException.Kind kind(Status.Code code) {
        VertexLlmClient client = new VertexLlmClient(r -> {
            throw ApiExceptionFactory.createException(new RuntimeException("user text here"), GrpcStatusCode.of(code), false);
        }, r -> List.of(), PREFIX);
        try {
            client.generate(new LlmRequest("m", "s", List.of(new UserText("x")), List.of(), 10), null);
        } catch (LlmException e) {
            assertThat(e.getMessage()).doesNotContain("user text");
            return e.kind();
        }
        throw new AssertionError("no exception");
    }

    @Test
    void rejectsNonObjectJson() {
        assertThatThrownBy(() -> VertexLlmClient.struct("[1]")).isInstanceOf(IllegalArgumentException.class);
        assertThat(VertexLlmClient.struct(" ").getFieldsCount()).isZero();
    }
}
