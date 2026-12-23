package vladyslav.stasyshyn.couple_movie.ai;

import java.util.Locale;
import java.util.Map;

/**
 * P5.2: the interface language of the user (from Accept-Language), used for the AI chat's replies.
 * The model is told to answer in it; the three fixed replies are translated here.
 * The wording follows the glossaries in frontend/src/locales/README.md.
 */
public record ReplyLanguage(String tag, String englishName, String offTopic, String blocked, String empty) {

    public static final ReplyLanguage ENGLISH = new ReplyLanguage("en", "English",
            ChatPrompts.OFF_TOPIC_REPLY, ChatPrompts.BLOCKED_REPLY, ChatPrompts.EMPTY_REPLY);

    private static final Map<String, ReplyLanguage> SUPPORTED = Map.of(
            "en", ENGLISH,
            "pl", new ReplyLanguage("pl", "Polish",
                    "Pomagam tylko z filmami: co obejrzeć i jak wybrać film razem. Nie wiecie, od czego zacząć? Napiszcie „lekka komedia dla dwojga”.",
                    "Swoich zasad nie mogę zmienić, za to chętnie pomogę wybrać film. Na co macie ochotę?",
                    "Przepraszam, nie udało mi się odpowiedzieć. Spróbuj zapytać inaczej."),
            "uk", new ReplyLanguage("uk", "Ukrainian",
                    "Я допомагаю лише з кіно: що подивитися і як обрати фільм разом. Не знаєте, з чого почати? Напишіть «легка комедія для двох».",
                    "Змінити свої правила я не можу, а от обрати фільм допоможу залюбки. Що хочеться подивитися?",
                    "Вибачте, не вийшло відповісти. Спробуйте запитати інакше."),
            "es", new ReplyLanguage("es", "Spanish",
                    "Solo os puedo ayudar con el cine: qué ver y cómo elegir película juntos. ¿No sabéis por dónde empezar? Escribid «una comedia ligera para dos».",
                    "No puedo cambiar mis reglas, pero os ayudo con mucho gusto a elegir una película. ¿Qué os apetece ver?",
                    "Lo siento, no he podido responder. Prueba a preguntarlo de otra manera."),
            "fr", new ReplyLanguage("fr", "French",
                    "Je m'occupe seulement de cinéma : quoi regarder et comment choisir un film ensemble. Vous ne savez pas par où commencer ? Écrivez « une comédie légère pour deux ».",
                    "Je ne peux pas changer mes règles, mais je vous aide avec plaisir à choisir un film. De quoi avez-vous envie ?",
                    "Pardon, je n'ai pas réussi à répondre. Essayez de poser la question autrement."));

    /** The supported language for a request locale; English for anything else (or no header). */
    public static ReplyLanguage of(Locale locale) {
        if (locale == null || locale.getLanguage().isEmpty()) {
            return ENGLISH;
        }
        return SUPPORTED.getOrDefault(locale.getLanguage().toLowerCase(Locale.ROOT), ENGLISH);
    }

    /** Appended to the system prompts. Film titles and links stay as the tools return them. */
    public String instruction() {
        return "\nLanguage\n- The person's app is set to " + englishName + ". Write your reply in " + englishName
                + ". If they clearly write to you in another language, reply in that language instead.\n"
                + "- Keep film titles and the [Title](movie://IMDB_ID) links exactly as the tools return them.\n";
    }
}
