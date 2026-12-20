package vladyslav.stasyshyn.couple_movie.ai;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * IMP-16 guardrail on the way out, applied to streamed text as it arrives:
 * <ul>
 *   <li>placeholders become the original names again ({@link PiiRedactor#restore});</li>
 *   <li>film links {@code [Title](movie://tt123)} stay only when the id is in our catalogue and the title matches,
 *       and then also produce one film card; otherwise only the title text remains (no card, no link);</li>
 *   <li>any other link or image ({@code [x](https://...)}) loses its target, so injected text cannot make the
 *       browser load or offer an outside URL.</li>
 * </ul>
 * Text that might be the start of a placeholder or link is held back until it can be decided.
 */
final class AnswerFilter {

    private static final Pattern PLACEHOLDER = Pattern.compile("^\\[(PERSON|EMAIL|NUMBER)_\\d{1,3}]");
    private static final Pattern FILM_LINK = Pattern.compile("^\\[([^\\[\\]\\n]{1,200})]\\(movie://(tt\\d{1,10})\\)");
    private static final Pattern OTHER_LINK = Pattern.compile("^\\[([^\\[\\]\\n]{0,200})]\\(([^()\\s]{0,500})\\)");
    /** Longest text held back while waiting to see whether it is a link. */
    private static final int MAX_PENDING = 720;

    private final PiiRedactor redactor;
    private final Function<String, Optional<ChatEvent.FilmCard>> catalogue;
    private final Consumer<ChatEvent> sink;
    private final StringBuilder pending = new StringBuilder();
    private final StringBuilder output = new StringBuilder();
    private final Map<String, ChatEvent.FilmCard> cards = new LinkedHashMap<>();
    private final List<String> droppedFilmIds = new ArrayList<>();

    AnswerFilter(PiiRedactor redactor, Function<String, Optional<ChatEvent.FilmCard>> catalogue, Consumer<ChatEvent> sink) {
        this.redactor = redactor;
        this.catalogue = catalogue;
        this.sink = sink;
    }

    void accept(String chunk) {
        if (chunk == null || chunk.isEmpty()) {
            return;
        }
        pending.append(chunk);
        drain(false);
    }

    /** Flushes what is still held back; call once at the end of the answer. */
    void finish() {
        drain(true);
    }

    /** The cleaned answer as the user saw it. */
    String text() {
        return output.toString();
    }

    List<ChatEvent.FilmCard> cards() {
        return List.copyOf(cards.values());
    }

    /** Film ids the model linked that are not in the catalogue (or whose title did not match). */
    List<String> droppedFilmIds() {
        return List.copyOf(droppedFilmIds);
    }

    private void drain(boolean last) {
        StringBuilder emit = new StringBuilder();
        while (!pending.isEmpty()) {
            int open = pending.indexOf("[");
            if (open < 0) {
                emit.append(pending);
                pending.setLength(0);
                break;
            }
            emit.append(pending, 0, open);
            pending.delete(0, open);
            String rest = pending.toString();

            Matcher placeholder = PLACEHOLDER.matcher(rest);
            if (placeholder.lookingAt()) {
                emit.append(redactor.restore(placeholder.group()));
                pending.delete(0, placeholder.end());
                continue;
            }
            Matcher film = FILM_LINK.matcher(rest);
            if (film.lookingAt()) {
                emit.append(film(film.group(1), film.group(2)));
                pending.delete(0, film.end());
                continue;
            }
            Matcher other = OTHER_LINK.matcher(rest);
            if (other.lookingAt()) {
                emit.append(redactor.restore(other.group(1)));
                pending.delete(0, other.end());
                continue;
            }
            if (!last && couldStillMatch(rest)) {
                break;
            }
            // A plain bracket: emit it and look further.
            emit.append('[');
            pending.deleteCharAt(0);
        }
        if (!emit.isEmpty()) {
            String text = emit.toString();
            output.append(text);
            sink.accept(new ChatEvent.Token(text));
        }
    }

    private static boolean couldStillMatch(String rest) {
        if (rest.length() > MAX_PENDING) {
            return false;
        }
        int close = rest.indexOf(']');
        if (close < 0) {
            return rest.indexOf('\n') < 0;
        }
        if (close == rest.length() - 1) {
            return true;
        }
        if (rest.charAt(close + 1) != '(') {
            return false;
        }
        return rest.indexOf(')', close) < 0 && rest.indexOf('\n', close) < 0;
    }

    private String film(String modelTitle, String imdbId) {
        String title = redactor.restore(modelTitle);
        Optional<ChatEvent.FilmCard> card = catalogue.apply(imdbId);
        // F-13: the model may write the localised title or the English one; both are the same catalogue film.
        if (card.isEmpty() || !(sameTitle(title, card.get().title()) || sameTitle(title, card.get().originalTitle()))) {
            droppedFilmIds.add(imdbId);
            return title;
        }
        if (cards.putIfAbsent(imdbId, card.get()) == null) {
            sink.accept(new ChatEvent.Card(card.get()));
        }
        return "[" + title + "](movie://" + imdbId + ")";
    }

    static boolean sameTitle(String a, String b) {
        String x = normalise(a);
        String y = normalise(b);
        return !x.isEmpty() && !y.isEmpty() && (x.contains(y) || y.contains(x));
    }

    private static String normalise(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }
}
