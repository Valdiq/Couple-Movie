package vladyslav.stasyshyn.couple_movie.ai.embedding;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.transformers.TransformersEmbeddingModel;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Phase 3 item 5: the real pinned model, loaded with the app's tokenizer settings, maps a query in each approved
 * language (EN, PL, UK, DE, ES, FR, PT-BR, IT) closest to the matching English film text. Needs the downloaded files
 * ({@code scripts/verify-embedding-model.sh <dir>}, then {@code EMBEDDING_SMOKE_MODEL_DIR=<dir>}); runs in the
 * "Embedding model" workflow and is skipped in the normal offline suite.
 */
@EnabledIfEnvironmentVariable(named = "EMBEDDING_SMOKE_MODEL_DIR", matches = ".+")
class MultilingualModelSmokeTest {

    private static final List<String> FILMS = List.of(
            "Title: Before Sunrise\nGenres: Romance, Drama\nPlot: Two strangers fall in love while walking through Paris.",
            "Title: The Conjuring\nGenres: Horror\nPlot: A family is terrorised by ghosts in their haunted farmhouse.",
            "Title: Moneyball\nGenres: Sport, Drama\nPlot: A baseball manager builds a winning team with statistics.",
            "Title: Interstellar\nGenres: Sci-Fi\nPlot: Astronauts travel through a wormhole to find a new planet.");

    private static final Map<String, List<String>> QUERIES = Map.of(
            "EN", List.of("a romantic love story in Paris", "a scary film about ghosts in a haunted house"),
            "PL", List.of("romantyczna historia miłosna w Paryżu", "straszny film o duchach w nawiedzonym domu"),
            "UK", List.of("романтична історія кохання в Парижі", "страшний фільм про привидів у будинку з привидами"),
            "DE", List.of("eine romantische Liebesgeschichte in Paris", "ein gruseliger Film über Geister in einem Spukhaus"),
            "ES", List.of("una historia de amor romántica en París", "una película de terror sobre fantasmas en una casa embrujada"),
            "FR", List.of("une histoire d'amour romantique à Paris", "un film effrayant sur des fantômes dans une maison hantée"),
            "PT-BR", List.of("uma história de amor romântica em Paris", "um filme assustador sobre fantasmas em uma casa mal-assombrada"),
            "IT", List.of("una storia d'amore romantica a Parigi", "un film spaventoso sui fantasmi in una casa infestata"));

    static TransformersEmbeddingModel model;

    @BeforeAll
    static void load() throws Exception {
        Path dir = Path.of(System.getenv("EMBEDDING_SMOKE_MODEL_DIR"));
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addLast(new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml")).get(0));
        Map<String, String> options = Binder.get(env)
                .bind("spring.ai.embedding.transformer.tokenizer.options", Bindable.mapOf(String.class, String.class))
                .orElse(Map.of());

        model = new TransformersEmbeddingModel();
        model.setModelResource(dir.resolve("model.onnx").toUri().toString());
        model.setTokenizerResource(dir.resolve("tokenizer.json").toUri().toString());
        model.setTokenizerOptions(options);
        model.setResourceCacheDirectory(Files.createTempDirectory("onnx-cache").toString());
        model.afterPropertiesSet();
    }

    @Test
    void producesVectorsOfTheColumnSize() {
        assertThat(model.embed("test").length).isEqualTo(384);
    }

    @Test
    void aBatchOfShortAndLongTextsEmbeds() {
        List<float[]> vectors = model.embed(List.of("short", "long plot ".repeat(400)));
        assertThat(vectors).hasSize(2).allSatisfy(v -> assertThat(v).hasSize(384));
    }

    @Test
    void queriesInEveryApprovedLanguageFindTheMatchingFilm() {
        List<float[]> films = model.embed(FILMS);
        QUERIES.forEach((language, queries) -> {
            for (int expected = 0; expected < queries.size(); expected++) {
                float[] q = model.embed(queries.get(expected));
                int best = 0;
                for (int i = 1; i < films.size(); i++) {
                    if (cosine(q, films.get(i)) > cosine(q, films.get(best))) {
                        best = i;
                    }
                }
                assertThat(best).as("%s: %s", language, queries.get(expected)).isEqualTo(expected);
            }
        });
    }

    private static double cosine(float[] a, float[] b) {
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return dot / (Math.sqrt(na) * Math.sqrt(nb));
    }
}
