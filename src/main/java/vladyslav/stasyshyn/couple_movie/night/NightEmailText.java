package vladyslav.stasyshyn.couple_movie.night;

import vladyslav.stasyshyn.couple_movie.push.PushCategory;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;
import java.util.Map;

/**
 * R-27: the texts of the movie-night emails in the interface languages (en, es, fr, pl, uk). Placeholders: {@code
 * {name}} who made the change, {@code {group}} the group. The wording follows the glossaries in
 * frontend/src/locales/README.md; the setting named in the footer must match {@code push:settings.emailMovieNights}.
 */
record NightEmailText(String plannedSubject, String changedSubject, String cancelledSubject,
                      String planned, String changed, String cancelled, String inGroup,
                      String when, String film, String noFilm, String open, String footer) {

    static final NightEmailText ENGLISH = new NightEmailText(
            "Movie night planned", "Movie night changed", "Movie night cancelled",
            "{name} planned a movie night with you.", "{name} changed your movie night.",
            "{name} cancelled your movie night.", "Group: {group}",
            "When", "Film", "you'll pick it on the night",
            "Open it and say if you're coming:",
            "You get this email because you're in this movie night on CoupleMovie. To stop these emails, turn off "
                    + "\"Email me about movie nights\" in Profile > Notifications.");

    private static final Map<String, NightEmailText> SUPPORTED = Map.of(
            "en", ENGLISH,
            "es", new NightEmailText(
                    "Invitación a una noche de cine", "Cambios en la noche de cine", "Noche de cine cancelada",
                    "{name} te invita a una noche de cine.", "{name} ha cambiado vuestra noche de cine.",
                    "{name} ha cancelado vuestra noche de cine.", "Grupo: {group}",
                    "Cuándo", "Película", "la elegiréis sobre la marcha",
                    "Mira los detalles y di si vienes:",
                    "Recibes este correo porque te han invitado a una noche de cine en CoupleMovie. Para dejar de "
                            + "recibirlos, desactiva «Correos sobre noches de cine» en Perfil > Notificaciones."),
            "fr", new NightEmailText(
                    "Invitation à une soirée ciné", "Du nouveau pour la soirée ciné", "Soirée ciné annulée",
                    "{name} vous invite à une soirée ciné.", "{name} a modifié votre soirée ciné.",
                    "{name} a annulé votre soirée ciné.", "Groupe : {group}",
                    "Quand", "Film", "vous le choisirez sur place",
                    "Voyez les détails et dites si vous venez :",
                    "Vous recevez cet e-mail car on vous a invité à une soirée ciné sur CoupleMovie. Pour ne plus les "
                            + "recevoir, désactivez « E-mails sur les soirées ciné » dans Profil > Notifications."),
            "pl", new NightEmailText(
                    "Zaproszenie na wieczór filmowy", "Zmiany w wieczorze filmowym", "Wieczór filmowy odwołany",
                    "{name} zaprasza cię na wieczór filmowy.", "{name} zmienia plan waszego wieczoru filmowego.",
                    "{name} odwołuje wasz wieczór filmowy.", "Grupa: {group}",
                    "Kiedy", "Film", "wybierzecie na miejscu",
                    "Zobacz szczegóły i daj znać, czy będziesz:",
                    "Piszemy, bo masz zaproszenie na wieczór filmowy w CoupleMovie. Żeby nie dostawać takich "
                            + "wiadomości, wyłącz „E-maile o wieczorach filmowych” w sekcji Profil > Powiadomienia."),
            "uk", new NightEmailText(
                    "Запрошення на кіновечір", "Зміни в кіновечорі", "Кіновечір скасовано",
                    "{name} запрошує вас на кіновечір.", "{name} змінює план вашого кіновечора.",
                    "{name} скасовує ваш кіновечір.", "Група: {group}",
                    "Коли", "Фільм", "оберете на місці",
                    "Перегляньте деталі й дайте знати, чи будете:",
                    "Ви отримали цей лист, бо вас запросили на кіновечір у CoupleMovie. Щоб не отримувати таких "
                            + "листів, вимкніть «Листи про кіновечори» в розділі Профіль > Сповіщення."));

    /** The texts for a language tag; English for anything else. */
    static NightEmailText of(String lang) {
        return SUPPORTED.getOrDefault(lang == null ? "en" : lang.toLowerCase(Locale.ROOT), ENGLISH);
    }

    /** One email: its subject and plain-text body. */
    record Mail(String subject, String body) {
    }

    /**
     * @param localStart the wall-clock start in {@code timeZone}
     * @param title      the film in the recipient's language, null for "decide on the night"
     * @param group      the group's name, null for a couple
     */
    Mail compose(PushCategory category, String lang, String name, String group, LocalDateTime localStart,
                 String timeZone, String title, String link) {
        String subject = switch (category) {
            case MOVIE_NIGHT_CANCELLED -> cancelledSubject;
            case MOVIE_NIGHT_CHANGED -> changedSubject;
            default -> plannedSubject;
        };
        String headline = switch (category) {
            case MOVIE_NIGHT_CANCELLED -> cancelled;
            case MOVIE_NIGHT_CHANGED -> changed;
            default -> planned;
        };
        Locale locale = Locale.forLanguageTag(lang == null ? "en" : lang);
        String at = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.FULL, FormatStyle.SHORT).withLocale(locale)
                .format(localStart) + " (" + timeZone + ")";
        StringBuilder body = new StringBuilder(headline.replace("{name}", clean(name))).append("\n\n");
        if (group != null) {
            body.append(inGroup.replace("{group}", clean(group))).append('\n');
        }
        body.append(when).append(": ").append(at).append('\n');
        body.append(film).append(": ").append(title == null ? noFilm : clean(title)).append("\n\n");
        if (category != PushCategory.MOVIE_NIGHT_CANCELLED) {
            body.append(open).append('\n').append(link).append("\n\n");
        }
        body.append("-- \n").append(footer);
        return new Mail("CoupleMovie - " + subject, body.toString());
    }

    /** User-provided values on one line, without control characters, at most 120 characters. */
    static String clean(String value) {
        if (value == null) {
            return "";
        }
        String flat = value.replaceAll("\\p{Cntrl}", " ").strip();
        return flat.length() > 120 ? flat.substring(0, 120) : flat;
    }
}
