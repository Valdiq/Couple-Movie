package vladyslav.stasyshyn.couple_movie.translation;

import org.springframework.context.i18n.LocaleContext;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * F-13: the languages film data is translated into (the interface languages). English is the catalogue's own
 * language (OMDb) and never has translation rows. Tags match the frontend's ({@code pt-BR}, not {@code pt}).
 */
public final class ContentLanguage {

    public static final String ENGLISH = "en";

    /** Translated languages, in the order the backfill and the docs list them. */
    public static final List<String> TRANSLATED = List.of("pl", "uk", "de", "es", "fr", "pt-BR", "it");

    /** TMDB's ISO 639-1 code and preferred ISO 3166-1 region per tag (es-ES over es-MX, pt-BR over pt-PT). */
    record TmdbCode(String language, String region) {
    }

    private static final Map<String, TmdbCode> TMDB = Map.of(
            "pl", new TmdbCode("pl", "PL"),
            "uk", new TmdbCode("uk", "UA"),
            "de", new TmdbCode("de", "DE"),
            "es", new TmdbCode("es", "ES"),
            "fr", new TmdbCode("fr", "FR"),
            "pt-BR", new TmdbCode("pt", "BR"),
            "it", new TmdbCode("it", "IT"));

    private static final Map<String, String> ENGLISH_NAMES = Map.of(
            "pl", "Polish", "uk", "Ukrainian", "de", "German", "es", "Spanish", "fr", "French",
            "pt-BR", "Brazilian Portuguese", "it", "Italian");

    private ContentLanguage() {
    }

    /** The supported tag for a locale ({@code pt}, {@code pt-PT} and {@code pt-BR} all give {@code pt-BR}); English otherwise. */
    public static String of(Locale locale) {
        if (locale == null) {
            return ENGLISH;
        }
        String language = locale.getLanguage().toLowerCase(Locale.ROOT);
        if ("pt".equals(language)) {
            return "pt-BR";
        }
        return TMDB.containsKey(language) ? language : ENGLISH;
    }

    /** The language of the current request (Accept-Language), English outside a request or without the header. */
    public static String current() {
        LocaleContext context = LocaleContextHolder.getLocaleContext();
        return context == null ? ENGLISH : of(context.getLocale());
    }

    public static boolean isTranslated(String tag) {
        return tag != null && TMDB.containsKey(tag);
    }

    /** A request parameter tag in any case ({@code PT-br}) to the canonical tag, or empty when not a translated language. */
    public static Optional<String> parse(String tag) {
        if (tag == null) {
            return Optional.empty();
        }
        String t = tag.strip();
        return TRANSLATED.stream().filter(s -> s.equalsIgnoreCase(t)).findFirst();
    }

    static TmdbCode tmdbCode(String tag) {
        return TMDB.get(tag);
    }

    static String englishName(String tag) {
        return ENGLISH_NAMES.getOrDefault(tag, tag);
    }
}
