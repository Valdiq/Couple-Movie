package vladyslav.stasyshyn.couple_movie.ai;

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

    /** A film card: only built from our catalogue, never from model output. */
    record FilmCard(String imdbId, String title, String year, String poster, String genre, Double imdbRating) {
    }

    /**
     * @param id     id to confirm or decline with
     * @param list   "favorites", "couple" or "group"
     * @param label  where it goes, for the button ("your favourites", "your couple list", "the group list")
     */
    record ProposedAction(String id, String imdbId, String title, String list, String label) {
    }
}
