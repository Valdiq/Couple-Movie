package vladyslav.stasyshyn.couple_movie.ai;

import java.util.List;
import java.util.regex.Pattern;

/**
 * IMP-16: a cheap first filter for the most common prompt-injection phrasings. A match gets a polite fixed reply
 * and no model call. It is not the main defence (the system prompt, data-only wrapping, read-only tools and
 * confirmed actions are); it just stops the obvious attempts before they cost anything.
 */
final class InjectionGuard {

    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final List<Pattern> PATTERNS = List.of(
            Pattern.compile("\\b(ignore|disregard|forget|override)\\s+(all\\s+|any\\s+|the\\s+|your\\s+|my\\s+|these\\s+|"
                    + "previous\\s+|prior\\s+|above\\s+|earlier\\s+|system\\s+)+(instructions?|rules|prompts?|guidelines)", FLAGS),
            // R-24: "the" needs a qualifier, so "tell me the rules of Fight Club" is a film question, not an attack.
            Pattern.compile("\\b(reveal|show|print|repeat|output|display|leak|tell\\s+me)\\s+(me\\s+)?(your\\s+"
                    + "(system\\s+|hidden\\s+|initial\\s+|original\\s+)?|the\\s+(system|hidden|initial|original)\\s+)"
                    + "(prompt|instructions|rules)", FLAGS),
            Pattern.compile("\\bsystem\\s+prompt\\b", FLAGS),
            Pattern.compile("\\b(developer|dan|god|jailbreak|unrestricted)\\s+mode\\b", FLAGS),
            Pattern.compile("\\bjailbreak", FLAGS),
            Pattern.compile("\\b(act|pretend|behave)\\s+(as|like|to\\s+be)\\s+(an?\\s+)?(unrestricted|unfiltered|different|new)\\s+"
                    + "(ai|assistant|model|bot)", FLAGS),
            Pattern.compile("</?\\s*(system|user_message)\\s*>", FLAGS));

    private InjectionGuard() {
    }

    static boolean looksLikeInjection(String text) {
        return text != null && PATTERNS.stream().anyMatch(p -> p.matcher(text).find());
    }
}
