package vladyslav.stasyshyn.couple_movie.ai.embedding;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Offline stand-in for the ONNX model: a normalised bag of words hashed into {@code dimensions} buckets. A tiny
 * dictionary maps a few words of the approved languages onto English, so tests can check that the plumbing passes a
 * non-English query through to the vectors (the real model's cross-lingual quality is checked by
 * {@code MultilingualModelSmokeTest} in the embedding-model workflow). Texts containing {@code FAIL_MARKER} throw.
 */
public class FakeEmbeddingModel implements EmbeddingModel {

    public static final String FAIL_MARKER = "EMBEDDING-FAILS";

    private static final Map<String, String> TO_ENGLISH = Map.ofEntries(
            Map.entry("miłość", "love"), Map.entry("miłości", "love"), Map.entry("liebe", "love"),
            Map.entry("amour", "love"), Map.entry("amor", "love"), Map.entry("amore", "love"),
            Map.entry("кохання", "love"), Map.entry("paryż", "paris"), Map.entry("parigi", "paris"),
            Map.entry("париж", "paris"), Map.entry("paryżu", "paris"), Map.entry("parís", "paris"));

    private final int dimensions;
    private final AtomicInteger embeddedTexts = new AtomicInteger();
    private volatile Consumer<Integer> afterCall = n -> { };

    public FakeEmbeddingModel(int dimensions) {
        this.dimensions = dimensions;
    }

    /** Runs after each call with the number of texts embedded so far (to stop a run mid-way in tests). */
    public void afterCall(Consumer<Integer> hook) {
        this.afterCall = hook;
    }

    public int embeddedTexts() {
        return embeddedTexts.get();
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        List<Embedding> out = new ArrayList<>();
        for (String text : request.getInstructions()) {
            if (text.contains(FAIL_MARKER)) {
                throw new IllegalStateException("fake model refuses this text");
            }
            out.add(new Embedding(vector(text), out.size()));
        }
        afterCall.accept(embeddedTexts.addAndGet(out.size()));
        return new EmbeddingResponse(out);
    }

    @Override
    public float[] embed(Document document) {
        return vector(document.getText());
    }

    @Override
    public int dimensions() {
        return dimensions;
    }

    public float[] vector(String text) {
        float[] v = new float[dimensions];
        for (String word : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (word.length() < 3) {
                continue;
            }
            String w = TO_ENGLISH.getOrDefault(word, word);
            v[Math.floorMod(w.hashCode(), dimensions)] += 1f;
        }
        double norm = 0;
        for (float x : v) {
            norm += x * x;
        }
        if (norm == 0) {
            v[0] = 1f;
            return v;
        }
        float n = (float) Math.sqrt(norm);
        for (int i = 0; i < v.length; i++) {
            v[i] /= n;
        }
        return v;
    }
}
