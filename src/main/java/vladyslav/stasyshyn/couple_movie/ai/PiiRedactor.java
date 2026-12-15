package vladyslav.stasyshyn.couple_movie.ai;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * IMP-16 guardrail: personal data never reaches the model. Known names (the user, the partner, group members),
 * email addresses and long digit runs (phone, card or account numbers) become placeholders such as
 * {@code [PERSON_1]} before a request is built, and are put back in the answer. One instance serves one turn,
 * so every request of that turn (history, message, tool results) uses the same mapping.
 */
public final class PiiRedactor {

    static final Pattern PLACEHOLDER = Pattern.compile("\\[(PERSON|EMAIL|NUMBER)_(\\d{1,3})]");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}");
    // A digit, then digits and separators, then a digit; only runs of 9+ digits count (years and ranges do not).
    private static final Pattern NUMBER = Pattern.compile("\\+?\\d[\\d ().-]{6,}\\d");
    private static final int MIN_NUMBER_DIGITS = 9;
    private static final int MIN_NAME_LENGTH = 2;

    private final List<Pattern> namePatterns = new ArrayList<>();
    /** original (lower case for names) -> placeholder */
    private final Map<String, String> forward = new LinkedHashMap<>();
    /** placeholder -> original as first written */
    private final Map<String, String> backward = new LinkedHashMap<>();
    private final Map<String, Integer> counters = new LinkedHashMap<>();

    /** @param knownNames names, usernames and emails of the people in this chat; blanks and 1-letter values are ignored */
    public PiiRedactor(Collection<String> knownNames) {
        knownNames.stream()
                .filter(n -> n != null && n.strip().length() >= MIN_NAME_LENGTH)
                .map(String::strip)
                .distinct()
                // Longest first, so "Anna Maria" wins over "Anna".
                .sorted(Comparator.comparingInt(String::length).reversed())
                .forEach(n -> namePatterns.add(Pattern.compile(
                        "(?<![\\p{L}\\p{N}])" + Pattern.quote(n) + "(?![\\p{L}\\p{N}])",
                        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)));
    }

    /** Replaces personal data in {@code text} with placeholders. */
    public String redact(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String out = replace(EMAIL.matcher(text), "EMAIL", m -> true);
        out = replace(NUMBER.matcher(out), "NUMBER",
                m -> m.group().chars().filter(Character::isDigit).count() >= MIN_NUMBER_DIGITS);
        for (Pattern p : namePatterns) {
            out = replace(p.matcher(out), "PERSON", m -> true);
        }
        return out;
    }

    /** Puts the originals back; placeholders this turn never issued become "someone" (the model made them up). */
    public String restore(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        Matcher m = PLACEHOLDER.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String original = backward.get(m.group());
            m.appendReplacement(sb, Matcher.quoteReplacement(original != null ? original : "someone"));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private String replace(Matcher m, String kind, java.util.function.Predicate<Matcher> accept) {
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            if (!accept.test(m)) {
                m.appendReplacement(sb, Matcher.quoteReplacement(m.group()));
                continue;
            }
            String original = m.group();
            String key = kind + ":" + original.toLowerCase(Locale.ROOT);
            String placeholder = forward.computeIfAbsent(key, k -> {
                int n = counters.merge(kind, 1, Integer::sum);
                String p = "[" + kind + "_" + n + "]";
                backward.put(p, original);
                return p;
            });
            m.appendReplacement(sb, Matcher.quoteReplacement(placeholder));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
