package vladyslav.stasyshyn.couple_movie.ai.llm;

import com.google.api.gax.rpc.ApiException;
import com.google.api.gax.rpc.ServerStream;
import com.google.api.gax.rpc.StatusCode;
import com.google.cloud.vertexai.VertexAI;
import com.google.cloud.vertexai.api.Candidate;
import com.google.cloud.vertexai.api.Content;
import com.google.cloud.vertexai.api.FunctionCall;
import com.google.cloud.vertexai.api.FunctionCallingConfig;
import com.google.cloud.vertexai.api.FunctionDeclaration;
import com.google.cloud.vertexai.api.FunctionResponse;
import com.google.cloud.vertexai.api.GenerateContentRequest;
import com.google.cloud.vertexai.api.GenerateContentResponse;
import com.google.cloud.vertexai.api.GenerationConfig;
import com.google.cloud.vertexai.api.Part;
import com.google.cloud.vertexai.api.Tool;
import com.google.cloud.vertexai.api.ToolConfig;
import com.google.protobuf.ByteString;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.Struct;
import com.google.protobuf.Value;
import com.google.protobuf.util.JsonFormat;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * IMP-16: {@link LlmClient} on the Vertex AI SDK directly (not Spring AI's chat model), because the tool loop
 * must send Gemini's thought signatures back with function calls, and Spring AI 1.1 drops them. The
 * {@link VertexAI} bean already carries the EU endpoint, credentials and per-call deadlines (IMP-11).
 */
public class VertexLlmClient implements LlmClient {

    private final Function<GenerateContentRequest, GenerateContentResponse> unary;
    private final Function<GenerateContentRequest, Iterable<GenerateContentResponse>> streaming;
    private final String modelPrefix;

    public VertexLlmClient(VertexAI vertexAi) {
        this(request -> vertexAi.getPredictionServiceClient().generateContent(request),
                request -> {
                    ServerStream<GenerateContentResponse> stream =
                            vertexAi.getPredictionServiceClient().streamGenerateContentCallable().call(request);
                    return stream;
                },
                "projects/" + vertexAi.getProjectId() + "/locations/" + vertexAi.getLocation() + "/publishers/google/models/");
    }

    VertexLlmClient(Function<GenerateContentRequest, GenerateContentResponse> unary,
                    Function<GenerateContentRequest, Iterable<GenerateContentResponse>> streaming,
                    String modelPrefix) {
        this.unary = unary;
        this.streaming = streaming;
        this.modelPrefix = modelPrefix;
    }

    @Override
    public LlmResult generate(LlmRequest request, Consumer<String> onText) {
        GenerateContentRequest proto = toProto(request);
        Accumulator acc = new Accumulator(onText);
        try {
            if (onText == null) {
                acc.add(unary.apply(proto));
            } else {
                for (GenerateContentResponse chunk : streaming.apply(proto)) {
                    acc.add(chunk);
                }
            }
        } catch (ApiException e) {
            throw classify(e);
        }
        return new LlmResult(acc.text.toString(), acc.calls, acc.inputTokens, acc.outputTokens, acc.finishReason);
    }

    /** R-24: provider failures by what the chat can do about them (retry, say "busy", say "too slow"). */
    static LlmException classify(ApiException e) {
        StatusCode.Code code = e.getStatusCode() == null ? StatusCode.Code.UNKNOWN : e.getStatusCode().getCode();
        LlmException.Kind kind = switch (code) {
            case RESOURCE_EXHAUSTED -> LlmException.Kind.BUSY;
            case UNAVAILABLE, INTERNAL, ABORTED, UNKNOWN -> LlmException.Kind.UNAVAILABLE;
            case DEADLINE_EXCEEDED, CANCELLED -> LlmException.Kind.TIMEOUT;
            default -> LlmException.Kind.REJECTED;
        };
        return new LlmException(kind, code.name(), e);
    }

    GenerateContentRequest toProto(LlmRequest request) {
        GenerateContentRequest.Builder b = GenerateContentRequest.newBuilder()
                .setModel(modelPrefix + request.model())
                .setSystemInstruction(Content.newBuilder().setRole("system")
                        .addParts(Part.newBuilder().setText(request.system())))
                .setGenerationConfig(GenerationConfig.newBuilder()
                        .setMaxOutputTokens(request.maxOutputTokens())
                        .setTemperature(0.4f));
        for (LlmMessage message : request.messages()) {
            b.addContents(toContent(message));
        }
        if (!request.tools().isEmpty()) {
            Tool.Builder tool = Tool.newBuilder();
            for (ToolSpec spec : request.tools()) {
                tool.addFunctionDeclarations(FunctionDeclaration.newBuilder()
                        .setName(spec.name())
                        .setDescription(spec.description())
                        .setParametersJsonSchema(jsonValue(spec.jsonSchema())));
            }
            b.addTools(tool);
            if (!request.toolCallsAllowed()) {
                // R-24: with no tools declared Gemini may still try one (earlier calls are in the history) and
                // then return nothing; declared tools with mode NONE make it answer in text.
                b.setToolConfig(ToolConfig.newBuilder().setFunctionCallingConfig(
                        FunctionCallingConfig.newBuilder().setMode(FunctionCallingConfig.Mode.NONE)));
            }
        }
        return b.build();
    }

    private static Content toContent(LlmMessage message) {
        return switch (message) {
            case UserText u -> Content.newBuilder().setRole("user").addParts(Part.newBuilder().setText(u.text())).build();
            case AssistantText a -> {
                Content.Builder c = Content.newBuilder().setRole("model");
                if (!a.text().isEmpty()) {
                    c.addParts(Part.newBuilder().setText(a.text()));
                }
                for (ToolCall call : a.toolCalls()) {
                    Part.Builder part = Part.newBuilder().setFunctionCall(FunctionCall.newBuilder()
                            .setName(call.name()).setArgs(struct(call.argumentsJson())));
                    if (call.signature() != null) {
                        part.setThoughtSignature(ByteString.copyFrom(Base64.getDecoder().decode(call.signature())));
                    }
                    c.addParts(part);
                }
                yield c.build();
            }
            case ToolResults r -> {
                Content.Builder c = Content.newBuilder().setRole("user");
                for (ToolResult result : r.results()) {
                    c.addParts(Part.newBuilder().setFunctionResponse(FunctionResponse.newBuilder()
                            .setName(result.name()).setResponse(struct(result.json()))));
                }
                yield c.build();
            }
        };
    }

    static Struct struct(String json) {
        Struct.Builder b = Struct.newBuilder();
        try {
            JsonFormat.parser().ignoringUnknownFields().merge(json == null || json.isBlank() ? "{}" : json, b);
        } catch (InvalidProtocolBufferException e) {
            // Tool results are our own JSON objects; arguments come from the model. Neither should fail.
            throw new IllegalArgumentException("Not a JSON object", e);
        }
        return b.build();
    }

    private static Value jsonValue(String json) {
        Value.Builder b = Value.newBuilder();
        try {
            JsonFormat.parser().merge(json, b);
        } catch (InvalidProtocolBufferException e) {
            throw new IllegalArgumentException("Invalid tool schema", e);
        }
        return b.build();
    }

    private static final class Accumulator {
        final Consumer<String> onText;
        final StringBuilder text = new StringBuilder();
        final List<ToolCall> calls = new ArrayList<>();
        int inputTokens;
        int outputTokens;
        String finishReason;

        Accumulator(Consumer<String> onText) {
            this.onText = onText;
        }

        void add(GenerateContentResponse response) {
            if (response.hasUsageMetadata()) {
                var usage = response.getUsageMetadata();
                // Streaming chunks repeat the running totals; keep the largest seen.
                inputTokens = Math.max(inputTokens, usage.getPromptTokenCount());
                outputTokens = Math.max(outputTokens, usage.getCandidatesTokenCount() + usage.getThoughtsTokenCount());
            }
            if (response.hasPromptFeedback() && response.getPromptFeedback().getBlockReasonValue() != 0) {
                finishReason = "BLOCKED_PROMPT_" + response.getPromptFeedback().getBlockReason().name();
            }
            if (response.getCandidatesCount() == 0) {
                return;
            }
            Candidate candidate = response.getCandidates(0);
            if (candidate.getFinishReason() != Candidate.FinishReason.FINISH_REASON_UNSPECIFIED) {
                finishReason = candidate.getFinishReason().name();
            }
            for (Part part : candidate.getContent().getPartsList()) {
                if (part.getThought()) {
                    continue;
                }
                if (part.hasFunctionCall()) {
                    String signature = part.getThoughtSignature().isEmpty() ? null
                            : Base64.getEncoder().encodeToString(part.getThoughtSignature().toByteArray());
                    calls.add(new ToolCall("call_" + (calls.size() + 1), part.getFunctionCall().getName(),
                            json(part.getFunctionCall().getArgs()), signature));
                } else if (!part.getText().isEmpty()) {
                    text.append(part.getText());
                    if (onText != null) {
                        onText.accept(part.getText());
                    }
                }
            }
        }

        private static String json(Struct struct) {
            try {
                return JsonFormat.printer().omittingInsignificantWhitespace().print(struct);
            } catch (InvalidProtocolBufferException e) {
                return "{}";
            }
        }
    }
}
