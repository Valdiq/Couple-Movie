package vladyslav.stasyshyn.couple_movie.ai;

import java.util.Locale;
import java.util.Map;

/**
 * P5.2: the interface language of the user (from Accept-Language), used for the AI chat's replies.
 * The model is told to answer in it; the three fixed replies are translated here.
 * Non-English texts are machine-translated and need a native review (see frontend/src/locales/README.md).
 */
public record ReplyLanguage(String tag, String englishName, String offTopic, String blocked, String empty) {

    public static final ReplyLanguage ENGLISH = new ReplyLanguage("en", "English",
            ChatPrompts.OFF_TOPIC_REPLY, ChatPrompts.BLOCKED_REPLY, ChatPrompts.EMPTY_REPLY);

    private static final Map<String, ReplyLanguage> SUPPORTED = Map.of(
            "en", ENGLISH,
            "pl", new ReplyLanguage("pl", "Polish",
                    "Mogę pomóc tylko w sprawie filmów i wyboru, co obejrzeć razem. Chcesz pomysł? Spróbuj \"lekka komedia dla dwojga\".",
                    "Nie mogę zmienić sposobu, w jaki działam, ale chętnie pomogę wybrać film. Na co macie ochotę?",
                    "Przepraszam, nie udało mi się przygotować odpowiedzi. Możesz to ująć inaczej?"),
            "uk", new ReplyLanguage("uk", "Ukrainian",
                    "Я можу допомогти лише з фільмами та вибором, що подивитися разом. Хочете ідею? Спробуйте \"легка комедія для двох\".",
                    "Я не можу змінити те, як я працюю, але радо допоможу вибрати фільм. Що вам хочеться подивитися?",
                    "Вибачте, не вдалося скласти відповідь. Можете сформулювати інакше?"),
            "de", new ReplyLanguage("de", "German",
                    "Ich kann nur bei Filmen und der gemeinsamen Filmauswahl helfen. Lust auf eine Idee? Versuch es mit \"eine leichte Komödie für zwei\".",
                    "Ich kann nicht ändern, wie ich arbeite, aber ich helfe dir gern, einen Film auszusuchen. Worauf habt ihr Lust?",
                    "Entschuldigung, ich konnte keine Antwort zusammenstellen. Kannst du es anders formulieren?"),
            "es", new ReplyLanguage("es", "Spanish",
                    "Solo puedo ayudar con películas y con elegir qué ver juntos. ¿Quieres una idea? Prueba \"una comedia ligera para dos\".",
                    "No puedo cambiar cómo funciono, pero con gusto te ayudo a elegir una película. ¿Qué os apetece ver?",
                    "Lo siento, no he podido preparar una respuesta. ¿Puedes decirlo de otra manera?"),
            "fr", new ReplyLanguage("fr", "French",
                    "Je ne peux aider que pour les films et pour choisir quoi regarder ensemble. Une idée ? Essayez \"une comédie légère pour deux\".",
                    "Je ne peux pas changer ma façon de fonctionner, mais je vous aide volontiers à choisir un film. De quoi avez-vous envie ?",
                    "Désolé, je n'ai pas pu préparer de réponse. Pouvez-vous le formuler autrement ?"),
            "pt", new ReplyLanguage("pt-BR", "Brazilian Portuguese",
                    "Só posso ajudar com filmes e com a escolha do que assistir juntos. Quer uma ideia? Tente \"uma comédia leve para dois\".",
                    "Não posso mudar a forma como funciono, mas fico feliz em ajudar a escolher um filme. O que vocês estão a fim de ver?",
                    "Desculpe, não consegui montar uma resposta. Pode dizer de outro jeito?"),
            "it", new ReplyLanguage("it", "Italian",
                    "Posso aiutare solo con i film e con la scelta di cosa guardare insieme. Vuoi un'idea? Prova \"una commedia leggera per due\".",
                    "Non posso cambiare il mio modo di funzionare, ma ti aiuto volentieri a scegliere un film. Cosa avete voglia di vedere?",
                    "Scusa, non sono riuscito a preparare una risposta. Puoi dirlo in un altro modo?"));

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
