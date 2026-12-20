package vladyslav.stasyshyn.couple_movie.ai;

import com.fasterxml.jackson.annotation.JsonInclude;

/** IMP-16: what the chat stream sends to the browser, one Server-Sent Event each. */
public sealed interface ChatEvent {

    /** SSE event name. */
    String name();

    /** First event: the conversation this answer belongs to (new conversations get their id here). */
    record Meta(String conversationId) implements ChatEvent {
        public String name() {
            return "meta";
        }
    }

    /** A piece of answer text (personal data restored, unverified film links already removed). */
    record Token(String text) implements ChatEvent {
        public String name() {
            return "token";
        }
    }

    /** A film the answer mentions that exists in our catalogue. */
    record Card(FilmCard film) implements ChatEvent {
        public String name() {
            return "card";
        }
    }

    /** The model proposes adding a film to a list; nothing is written until the user confirms. */
    record Action(ProposedAction action) implements ChatEvent {
        public String name() {
            return "action";
        }
    }

    /** Last event of a successful answer. */
    record Done(String route) implements ChatEvent {
        public String name() {
            return "done";
        }
    }

    /** The answer stopped; {@code message} is written for the user, {@code code} is its stable id (P5.2). */
    record Error(String code, String message) implements ChatEvent {
        public String name() {
            return "error";
        }
    }

    /**
     * A film card: only built from our catalogue, never from model output.
     *
     * @param title         F-13: in the user's language when there is a translation
     * @param originalTitle the English catalogue title when it differs from {@code title}, else null
     */
    record FilmCard(String imdbId, String title, String year, String poster, String genre, Double imdbRating,
                    @JsonInclude(JsonInclude.Include.NON_NULL) String originalTitle) {
        public FilmCard(String imdbId, String title, String year, String poster, String genre, Double imdbRating) {
            this(imdbId, title, year, poster, genre, imdbRating, null);
        }
    }

    /**
     * @param id     id to confirm or decline with
     * @param list   "favorites", "couple" or "group"
     * @param label  where it goes, for the button ("your favourites", "your couple list", "the group list")
     */
    record ProposedAction(String id, String imdbId, String title, String list, String label) {
    }
}
