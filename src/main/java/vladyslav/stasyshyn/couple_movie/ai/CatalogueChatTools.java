package vladyslav.stasyshyn.couple_movie.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import vladyslav.stasyshyn.couple_movie.translation.ContentLanguage;
import vladyslav.stasyshyn.couple_movie.translation.MovieLocalizer;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient.ToolCall;
import vladyslav.stasyshyn.couple_movie.skips.SkipService;
import vladyslav.stasyshyn.couple_movie.series.ContentType;
import vladyslav.stasyshyn.couple_movie.service.AiVectorizationService;
import vladyslav.stasyshyn.couple_movie.ai.store.AiPendingAction.TargetList;
import vladyslav.stasyshyn.couple_movie.entity.CoupleMovie;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.entity.UserFavorite;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMember;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMovie;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMovieRating;
import vladyslav.stasyshyn.couple_movie.repository.CoupleMovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserFavoriteRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMemberRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMovieRatingRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupRepository;
import vladyslav.stasyshyn.couple_movie.service.MovieSearchService;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * IMP-16: the chat tools on our own data. Catalogue search uses the vector index when AI is on and the
 * Postgres text search otherwise or in addition. History only covers the asking user's own lists, their
 * couple list and their group, and never includes other people's names or emails. Groups appear as
 * {@code g1}, {@code g2}, ... instead of their join keys.
 */
@Component
public class CatalogueChatTools implements ChatTools {

    private static final Pattern IMDB_ID = Pattern.compile("tt\\d{1,10}");
    private static final int MAX_QUERY = 200;
    private static final int HISTORY_LIMIT = 25;
    private static final int PLOT_CHARS = 280;

    private final ObjectMapper json = new ObjectMapper();
    private final MovieRepository movies;
    private final MovieSearchService search;
    private final ObjectProvider<AiVectorizationService> vectorStore;
    private final UserRepository users;
    private final UserFavoriteRepository favorites;
    private final CoupleMovieRepository coupleMovies;
    private final WatchGroupMemberRepository members;
    private final WatchGroupRepository groups;
    private final WatchGroupMovieRepository groupMovies;
    private final WatchGroupMovieRatingRepository groupRatings;
    private final PendingActionService actions;
    private final SkipService skips;
    private final MovieLocalizer localizer;

    public CatalogueChatTools(MovieRepository movies, MovieSearchService search, ObjectProvider<AiVectorizationService> vectorStore,
                              UserRepository users, UserFavoriteRepository favorites, CoupleMovieRepository coupleMovies,
                              WatchGroupMemberRepository members, WatchGroupRepository groups,
                              WatchGroupMovieRepository groupMovies, WatchGroupMovieRatingRepository groupRatings,
                              PendingActionService actions, SkipService skips, MovieLocalizer localizer) {
        this.movies = movies;
        this.search = search;
        this.vectorStore = vectorStore;
        this.users = users;
        this.favorites = favorites;
        this.coupleMovies = coupleMovies;
        this.members = members;
        this.groups = groups;
        this.groupMovies = groupMovies;
        this.groupRatings = groupRatings;
        this.actions = actions;
        this.skips = skips;
        this.localizer = localizer;
    }

    @Override
    public ToolOutcome execute(ToolCall call, TurnContext context) {
        JsonNode args;
        try {
            args = json.readTree(call.argumentsJson() == null || call.argumentsJson().isBlank() ? "{}" : call.argumentsJson());
        } catch (JsonProcessingException e) {
            return error("Arguments must be a JSON object.");
        }
        User user = users.findById(context.userId()).orElse(null);
        if (user == null) {
            return error("Unknown user.");
        }
        return switch (call.name()) {
            case SEARCH -> searchCatalogue(user, args, context.language());
            case DETAILS -> details(args, context.language());
            case HISTORY -> history(user);
            case WHERE_TO_WATCH -> whereToWatch(args, context.language());
            case PROPOSE_ADD -> proposeAdd(user, context, args);
            default -> error("Unknown tool " + call.name() + ".");
        };
    }

    @Override
    public Optional<ChatEvent.FilmCard> film(String imdbId) {
        return film(imdbId, ContentLanguage.ENGLISH);
    }

    /** F-13: the card with the title in the user's language, the English one as {@code originalTitle}. */
    @Override
    public Optional<ChatEvent.FilmCard> film(String imdbId, String language) {
        if (imdbId == null || !IMDB_ID.matcher(imdbId).matches()) {
            return Optional.empty();
        }
        return movies.findById(imdbId).map(m -> localizer.movie(m, language)).map(m -> new ChatEvent.FilmCard(
                m.getImdbId(), m.getTitle(), m.getYear(), usable(m.getPoster()), m.getGenre(), m.getImdbRating(),
                m.getOriginalTitle()));
    }

    /**
     * F-09: twice the asked number of films is gathered and reranked by the user's own skips, so films near what they
     * skipped (or skipped recently) come last; nothing is dropped, because here the user asked.
     */
    private ToolOutcome searchCatalogue(User user, JsonNode args, String language) {
        String query = args.path("query").asText("").strip();
        if (query.isEmpty() || query.length() > MAX_QUERY) {
            return error("query must be 1 to " + MAX_QUERY + " characters.");
        }
        int limit = Math.max(1, Math.min(10, args.path("limit").asInt(6)));
        int gather = limit * 2;
        Map<String, Movie> found = new LinkedHashMap<>();
        AiVectorizationService index = vectorStore.getIfAvailable();
        if (index != null) {
            // Current-model vectors only; text search below fills up (and covers films not yet re-embedded).
            List<String> ids = index.similarImdbIds(query, gather);
            Map<String, Movie> byId = movies.findByImdbIdIn(ids).stream()
                    .collect(Collectors.toMap(Movie::getImdbId, m -> m, (a, b) -> a));
            ids.stream().map(byId::get).filter(Objects::nonNull).forEach(m -> found.putIfAbsent(m.getImdbId(), m));
        }
        if (found.size() < gather) {
            search.searchMovies(query, 0, gather, language).movies().forEach(m -> found.putIfAbsent(m.getImdbId(), m));
        }
        List<Movie> picked = skips.rerank(skips.profile(user.getId()), List.copyOf(found.keySet()))
                .stream().limit(limit).map(found::get).toList();
        List<Map<String, Object>> films = localizer.movies(picked, language).stream().map(m -> summary(m, true)).toList();
        return ok(Map.of("films", films, "count", films.size()));
    }

    private ToolOutcome details(JsonNode args, String language) {
        Optional<Movie> movie = catalogueMovie(args);
        if (movie.isEmpty()) {
            return error("That imdb_id is not in the CoupleMovie catalogue.");
        }
        Movie m = localizer.movie(movie.get(), language);
        Map<String, Object> out = summary(m, false);
        put(out, "plot", m.getPlot());
        put(out, "director", m.getDirector());
        put(out, "writer", m.getWriter());
        put(out, "actors", m.getActors());
        put(out, "runtime", m.getRuntime());
        put(out, "rated", m.getRated());
        put(out, "language", m.getLanguage());
        put(out, "country", m.getCountry());
        put(out, "awards", m.getAwards());
        put(out, "metascore", m.getMetascore());
        put(out, "imdb_votes", m.getImdbVotes());
        put(out, "episodes", m.getEpisodes());
        put(out, "series_status", m.getSeriesStatus());
        put(out, "networks", m.getNetworks());
        return ok(out);
    }

    private ToolOutcome whereToWatch(JsonNode args, String language) {
        Optional<Movie> movie = catalogueMovie(args).map(m -> localizer.movie(m, language));
        if (movie.isEmpty()) {
            return error("That imdb_id is not in the CoupleMovie catalogue.");
        }
        // shortcut: CoupleMovie stores no streaming availability yet (F-03 adds it); say so instead of guessing.
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("imdb_id", movie.get().getImdbId());
        out.put("title", movie.get().getTitle());
        out.put("services", List.of());
        out.put("note", "CoupleMovie has no streaming data for this film. Tell the user you don't know where it "
                + "streams; do not guess a service.");
        return ok(out);
    }

    private ToolOutcome history(User user) {
        Map<String, Object> out = new LinkedHashMap<>();
        List<UserFavorite> favs = favorites.findByUser(user).stream()
                .sorted(Comparator.comparing(UserFavorite::getId).reversed()).limit(HISTORY_LIMIT).toList();
        out.put("my_favourites", favs.stream().map(f -> {
            Map<String, Object> m = film(f.getImdbId(), f.getTitle(), f.getYear());
            put(m, "status", f.getWatchStatus());
            put(m, "my_rating", f.getUserRating());
            return m;
        }).toList());

        if (user.getPartnerId() != null) {
            List<CoupleMovie> list = coupleMovies.findByCoupleKey(CoupleMovie.buildCoupleKey(user.getId(), user.getPartnerId()));
            out.put("couple_list", list.stream().limit(HISTORY_LIMIT).map(c -> {
                Map<String, Object> m = film(c.getImdbId(), c.getTitle(), c.getYear());
                put(m, "status", c.getWatchStatus());
                m.put("both_want_it", c.isUserYouAdded() && c.isPartnerAdded());
                boolean iAmFirst = user.getId().equals(c.getUser1Id());
                put(m, "my_rating", iAmFirst ? c.getUser1Rating() : c.getUser2Rating());
                put(m, "partner_rating", iAmFirst ? c.getUser2Rating() : c.getUser1Rating());
                return m;
            }).toList());
        } else {
            out.put("couple_list", "No partner linked.");
        }

        List<Map<String, Object>> groupViews = new ArrayList<>();
        List<WatchGroupMember> memberships = myGroups(user);
        for (int i = 0; i < memberships.size(); i++) {
            Long groupId = memberships.get(i).getGroupId();
            List<WatchGroupMovie> films = groupMovies.findByGroupId(groupId).stream().limit(HISTORY_LIMIT).toList();
            Map<Long, List<WatchGroupMovieRating>> ratings = groupRatings
                    .findByGroupMovieIdIn(films.stream().map(WatchGroupMovie::getId).toList()).stream()
                    .collect(Collectors.groupingBy(WatchGroupMovieRating::getGroupMovieId));
            Map<String, Object> g = new LinkedHashMap<>();
            g.put("group_ref", "g" + (i + 1));
            g.put("members", members.countByGroupId(groupId));
            g.put("films", films.stream().map(f -> {
                List<WatchGroupMovieRating> rs = ratings.getOrDefault(f.getId(), List.of());
                Map<String, Object> m = film(f.getImdbId(), f.getTitle(), f.getYear());
                put(m, "status", f.getWatchStatus());
                m.put("members_who_want_it", rs.stream().filter(r -> Boolean.TRUE.equals(r.getWantsToWatch())).count());
                rs.stream().map(WatchGroupMovieRating::getRating).filter(Objects::nonNull)
                        .mapToDouble(Double::doubleValue).average()
                        .ifPresent(avg -> m.put("average_rating", Math.round(avg * 10) / 10.0));
                rs.stream().filter(r -> user.getId().equals(r.getUserId())).map(WatchGroupMovieRating::getRating)
                        .filter(Objects::nonNull).findFirst().ifPresent(r -> m.put("my_rating", r));
                return m;
            }).toList());
            groupViews.add(g);
        }
        out.put("groups", groupViews);
        return ok(out);
    }

    private ToolOutcome proposeAdd(User user, TurnContext context, JsonNode args) {
        Optional<Movie> movie = catalogueMovie(args);
        if (movie.isEmpty()) {
            return error("That imdb_id is not in the CoupleMovie catalogue, so it cannot be added.");
        }
        String list = args.path("list").asText("");
        TargetList target;
        String groupKey = null;
        switch (list) {
            case "favorites" -> target = TargetList.FAVORITES;
            case "couple" -> {
                if (user.getPartnerId() == null) {
                    return error("The user has no partner linked, so there is no couple list.");
                }
                target = TargetList.COUPLE;
            }
            case "group" -> {
                List<WatchGroupMember> mine = myGroups(user);
                String ref = args.path("group_ref").asText("");
                int index = ref.matches("g\\d{1,3}") ? Integer.parseInt(ref.substring(1)) - 1 : -1;
                if (index < 0 || index >= mine.size()) {
                    return error("Unknown group_ref; call our_history for the user's groups.");
                }
                Long groupId = mine.get(index).getGroupId();
                groupKey = groups.findById(groupId).map(g -> g.getGroupKey()).orElse(null);
                if (groupKey == null) {
                    return error("Unknown group_ref; call our_history for the user's groups.");
                }
                target = TargetList.GROUP;
            }
            default -> {
                return error("list must be favorites, couple or group.");
            }
        }
        ChatEvent.ProposedAction action = actions.propose(user.getId(), context.conversationId(),
                movie.get().getImdbId(), Objects.toString(movie.get().getTitle(), movie.get().getImdbId()), target, groupKey);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "waiting_for_user_confirmation");
        out.put("imdb_id", action.imdbId());
        out.put("list", action.list());
        out.put("note", "Nothing is added yet. Tell the user to press Confirm if they want it.");
        return new ToolOutcome(write(out), action);
    }

    private List<WatchGroupMember> myGroups(User user) {
        return members.findByUserId(user.getId()).stream()
                .sorted(Comparator.comparing(WatchGroupMember::getGroupId)).toList();
    }

    private Optional<Movie> catalogueMovie(JsonNode args) {
        String id = args.path("imdb_id").asText("");
        return IMDB_ID.matcher(id).matches() ? movies.findById(id) : Optional.empty();
    }

    private static Map<String, Object> summary(Movie m, boolean shortPlot) {
        Map<String, Object> out = film(m.getImdbId(), m.getTitle(), m.getYear());
        put(out, "original_title", m.getOriginalTitle());
        put(out, "genres", m.getGenre());
        put(out, "imdb_rating", m.getImdbRating());
        if (ContentType.isSeries(m.getType())) {
            // F-10: so the assistant can say "a series" and answer "a show we can binge".
            out.put("type", "series");
            put(out, "seasons", m.getSeasons());
        }
        if (shortPlot && m.getPlot() != null) {
            out.put("plot", m.getPlot().length() > PLOT_CHARS ? m.getPlot().substring(0, PLOT_CHARS) + "..." : m.getPlot());
        }
        return out;
    }

    private static Map<String, Object> film(String imdbId, String title, String year) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("imdb_id", imdbId);
        put(m, "title", title);
        put(m, "year", year);
        return m;
    }

    private static void put(Map<String, Object> m, String key, Object value) {
        if (value != null && !"N/A".equals(value) && !"".equals(value)) {
            m.put(key, value instanceof Enum<?> e ? e.name().toLowerCase(java.util.Locale.ROOT) : value);
        }
    }

    private static String usable(String poster) {
        return poster == null || poster.isBlank() || "N/A".equals(poster) ? null : poster;
    }

    private ToolOutcome ok(Map<String, Object> body) {
        return ToolOutcome.of(write(body));
    }

    private ToolOutcome error(String message) {
        return ToolOutcome.of(write(Map.of("error", message)));
    }

    private String write(Object body) {
        try {
            return json.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            return "{\"error\":\"internal\"}";
        }
    }
}
