package vladyslav.stasyshyn.couple_movie.ai;

import vladyslav.stasyshyn.couple_movie.translation.ContentLanguage;

import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.ToolCall;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.ToolSpec;

import java.util.List;
import java.util.Optional;

/**
 * IMP-16: the tools the chat model may call, and the catalogue lookup behind film cards. Tools only read; the one
 * "write" tool, {@code propose_add_to_list}, stores a proposal that the user must confirm through a separate
 * endpoint. Results are JSON objects; the engine redacts personal data before the model sees them.
 */
public interface ChatTools {

    String SEARCH = "search_catalogue";
    String DETAILS = "film_details";
    String HISTORY = "our_history";
    String WHERE_TO_WATCH = "where_to_watch";
    String PROPOSE_ADD = "propose_add_to_list";

    List<ToolSpec> SPECS = List.of(
            new ToolSpec(SEARCH,
                    "Search the CoupleMovie catalogue of films and TV series by mood, genre, theme, title or similar "
                            + "titles. Returns up to 'limit' titles with imdb_id, title, year, genres, rating and a "
                            + "short plot; series also have type 'series' and seasons. Put 'TV series' in the query "
                            + "to look for series.",
                    """
                    {"type":"object","properties":{
                      "query":{"type":"string","description":"What to look for, in a few words","maxLength":200},
                      "limit":{"type":"integer","minimum":1,"maximum":10}},
                     "required":["query"]}"""),
            new ToolSpec(DETAILS,
                    "Details of one catalogue film or series: plot, genres, director, cast, runtime, ratings, awards; "
                            + "for a series also seasons, episodes, status and networks.",
                    """
                    {"type":"object","properties":{"imdb_id":{"type":"string","description":"IMDb id like tt0133093"}},
                     "required":["imdb_id"]}"""),
            new ToolSpec(HISTORY,
                    "What this user, their partner and their watch groups already saved, watched and rated. "
                            + "Groups are referred to as group_ref values such as g1.",
                    """
                    {"type":"object","properties":{}}"""),
            new ToolSpec(WHERE_TO_WATCH,
                    "Where a catalogue film can be watched, from data CoupleMovie already has. May have no data.",
                    """
                    {"type":"object","properties":{"imdb_id":{"type":"string"}},"required":["imdb_id"]}"""),
            new ToolSpec(PROPOSE_ADD,
                    "Propose adding a catalogue film to a list. Nothing changes until the user presses Confirm. "
                            + "Only use it when the user asked to add or save a film.",
                    """
                    {"type":"object","properties":{
                      "imdb_id":{"type":"string"},
                      "list":{"type":"string","enum":["favorites","couple","group"]},
                      "group_ref":{"type":"string","description":"Required for list=group, from our_history"}},
                     "required":["imdb_id","list"]}"""));

    /** Runs one tool call for the user in {@code context}. Never throws for bad arguments: returns an error object. */
    ToolOutcome execute(ToolCall call, TurnContext context);

    /** The card for a catalogue film, or empty when the id is not in our catalogue. */
    Optional<ChatEvent.FilmCard> film(String imdbId);

    /** F-13: the card with the title in {@code language} (a ContentLanguage tag) where there is a translation. */
    default Optional<ChatEvent.FilmCard> film(String imdbId, String language) {
        return film(imdbId);
    }

    /** Who is asking, in which conversation, and (F-13) in which language film data is shown. */
    record TurnContext(Long userId, String conversationId, String language) {
        public TurnContext(Long userId, String conversationId) {
            this(userId, conversationId, ContentLanguage.ENGLISH);
        }

        public TurnContext {
            language = language == null ? ContentLanguage.ENGLISH : language;
        }
    }

    /** @param action set when the tool proposed an action the user must confirm */
    record ToolOutcome(String json, ChatEvent.ProposedAction action) {
        public static ToolOutcome of(String json) {
            return new ToolOutcome(json, null);
        }
    }
}
