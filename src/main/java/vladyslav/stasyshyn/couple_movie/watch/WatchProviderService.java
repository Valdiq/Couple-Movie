package vladyslav.stasyshyn.couple_movie.watch;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.surprise.WatchAvailability;
import vladyslav.stasyshyn.couple_movie.translation.TmdbRef;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * F-03: where to watch a film in a country (stream, free, rent, buy), from TMDB's watch providers, whose data comes
 * from JustWatch and must be credited next to it. One TMDB answer holds every country; it is cached per film in the
 * database for {@code app.watch.cache-ttl}. Without a TMDB key nothing is fetched: films without a cache row answer
 * {@code available: false} and the app shows no provider section.
 *
 * <p>Country: the person's setting, else the browser's country the app sends, else US. "My services" are TMDB
 * provider ids (the same in every country). As the F-14 {@link WatchAvailability}, it keeps the Surprise Me
 * candidates that stream (subscription or free) on one of the caller's services.
 */
@Service
@Slf4j
public class WatchProviderService implements WatchAvailability {

    public static final String DEFAULT_COUNTRY = "US";
    static final String LOGO_BASE = "https://image.tmdb.org/t/p/w92";
    static final String LINK_BASE = "https://www.themoviedb.org/";
    private static final Pattern COUNTRY = Pattern.compile("[A-Za-z]{2}");
    private static final Pattern IMDB_ID = Pattern.compile("tt\\d{1,10}");
    private static final Pattern LOGO = Pattern.compile("/[A-Za-z0-9_-]{1,80}\\.(jpg|jpeg|png|svg)");
    private static final Map<String, List<String>> GROUPS = Map.of(
            "stream", List.of("flatrate"), "free", List.of("free", "ads"), "rent", List.of("rent"),
            "buy", List.of("buy"));

    public record Provider(int id, String name, String logoUrl, boolean mine) {
    }

    /**
     * @param available    false when there is no provider data to show (no TMDB key and nothing cached, or TMDB down)
     * @param link         TMDB's watch page for the film in that country; every provider links there
     * @param onMyServices the film streams on one of the caller's services
     * @param attribution  the credit that must be shown next to the data
     */
    public record FilmProviders(boolean available, String country, String link, List<Provider> stream,
                                List<Provider> free, List<Provider> rent, List<Provider> buy, boolean onMyServices,
                                String attribution) {
    }

    public record WatchService(int id, String name, String logoUrl) {
    }

    /** @param country the saved country, or null to use the browser's */
    public record Settings(boolean available, String country, List<WatchService> services) {
    }

    /**
     * Every field may be absent: a missing or null {@code country} means automatic (the browser's); a missing
     * {@code services} keeps the saved ones.
     */
    public record SettingsUpdate(String country, List<WatchService> services) {
    }

    public record Catalog(boolean available, String country, List<String> countries, List<WatchService> providers) {
    }

    private record Timed<T>(T value, Instant at) {
    }

    public static final String ATTRIBUTION = "Streaming data provided by JustWatch";

    private final WatchProviderRepository repo;
    private final TmdbWatchClient tmdb;
    private final WatchProperties props;
    private final ObjectMapper json;
    private final Clock clock;
    private final Map<String, Timed<List<WatchService>>> catalogs = new ConcurrentHashMap<>();
    private volatile Timed<List<String>> countries;

    @Autowired
    public WatchProviderService(WatchProviderRepository repo, TmdbWatchClient tmdb, WatchProperties props,
                                ObjectMapper json) {
        this(repo, tmdb, props, json, Clock.systemUTC());
    }

    WatchProviderService(WatchProviderRepository repo, TmdbWatchClient tmdb, WatchProperties props, ObjectMapper json,
                         Clock clock) {
        this.repo = repo;
        this.tmdb = tmdb;
        this.props = props;
        this.json = json;
        this.clock = clock;
    }

    /** The saved country, else a valid requested one (the browser's), else US. */
    public String country(User user, String requested) {
        String saved = user == null ? null : repo.country(user.getId());
        if (saved != null) {
            return saved;
        }
        return requested != null && COUNTRY.matcher(requested.strip()).matches()
                ? requested.strip().toUpperCase(Locale.ROOT) : DEFAULT_COUNTRY;
    }

    public FilmProviders forFilm(String imdbId, User user, String requestedCountry) {
        if (imdbId == null || !IMDB_ID.matcher(imdbId).matches()) {
            throw new BadRequestException("Not a valid IMDb id.");
        }
        if (!repo.movieExists(imdbId)) {
            throw new ResourceNotFoundException("Movie not found");
        }
        String country = country(user, requestedCountry);
        Optional<WatchProviderRepository.Cached> cached = repo.find(imdbId, country);
        JsonNode region;
        if (cached.isPresent() && fresh(cached.get().fetchedAt())) {
            region = parse(cached.get().json());
        } else {
            Optional<JsonNode> fetched = tmdb.enabled() ? fetch(imdbId, cached.map(WatchProviderRepository.Cached::ref))
                    : Optional.empty();
            if (fetched.isPresent()) {
                region = fetched.get().path(country);
            } else if (cached.isPresent()) {
                region = parse(cached.get().json()); // TMDB down or no key: the older answer is still worth showing
            } else {
                return new FilmProviders(false, country, null, List.of(), List.of(), List.of(), List.of(), false,
                        ATTRIBUTION);
            }
        }
        Set<Integer> mine = user == null ? Set.of() : serviceIds(user);
        List<Provider> stream = providers(region.path("stream"), mine);
        List<Provider> free = providers(region.path("free"), mine);
        boolean onMine = stream.stream().anyMatch(Provider::mine) || free.stream().anyMatch(Provider::mine);
        return new FilmProviders(true, country, safeLink(region.path("link").asText(null)), stream, free,
                providers(region.path("rent"), mine), providers(region.path("buy"), mine), onMine, ATTRIBUTION);
    }

    /** F-14: the candidates (best first) that stream on one of the caller's services in their country. */
    @Override
    public List<String> available(List<String> imdbIds, User user, String requestedCountry) {
        Set<Integer> mine = serviceIds(user);
        if (mine.isEmpty()) {
            return imdbIds; // nothing to filter by; the app offers the filter only to people with services
        }
        String country = country(user, requestedCountry);
        Map<String, WatchProviderRepository.Cached> cached = repo.findAll(imdbIds, country);
        int fetches = 0;
        boolean tmdbUp = tmdb.enabled();
        List<String> out = new ArrayList<>();
        for (String id : imdbIds) {
            WatchProviderRepository.Cached c = cached.get(id);
            JsonNode region = null;
            if (c != null && (fresh(c.fetchedAt()) || !tmdbUp || fetches >= props.maxFetchesPerCheck())) {
                region = parse(c.json());
            } else if (tmdbUp && fetches < props.maxFetchesPerCheck()) {
                fetches++;
                Optional<JsonNode> all = fetch(id, Optional.empty());
                if (all.isPresent()) {
                    region = all.get().path(country);
                } else {
                    tmdbUp = false; // TMDB failed once: do not make the person wait for more failures
                    region = c == null ? null : parse(c.json());
                }
            }
            if (region != null && streamsOn(region, mine)) {
                out.add(id);
            }
        }
        return out;
    }

    public Settings settings(User user) {
        List<WatchService> services = repo.services(user.getId()).stream()
                .map(s -> new WatchService(s.id(), s.name(), logoUrl(s.logo()))).toList();
        return new Settings(tmdb.enabled(), repo.country(user.getId()), services);
    }

    public Settings updateSettings(User user, SettingsUpdate update) {
        if (update == null) {
            throw new BadRequestException("A body is required.");
        }
        String country = null;
        if (update.country() != null && !update.country().isBlank()) {
            if (!COUNTRY.matcher(update.country().strip()).matches()) {
                throw new BadRequestException("country must be a two-letter country code.");
            }
            country = update.country().strip().toUpperCase(Locale.ROOT);
        }
        List<WatchProviderRepository.ServiceRow> rows;
        if (update.services() == null) {
            rows = repo.services(user.getId());
        } else {
            if (update.services().size() > props.maxServices()) {
                throw new BadRequestException("At most " + props.maxServices() + " services.");
            }
            Map<Integer, WatchProviderRepository.ServiceRow> byId = new LinkedHashMap<>();
            for (WatchService s : update.services()) {
                if (s == null || s.id() <= 0 || s.name() == null || s.name().isBlank() || s.name().strip().length() > 100) {
                    throw new BadRequestException("Each service needs an id and a name of at most 100 characters.");
                }
                byId.putIfAbsent(s.id(), new WatchProviderRepository.ServiceRow(s.id(), s.name().strip(),
                        logoPath(s.logoUrl())));
            }
            rows = List.copyOf(byId.values());
        }
        repo.saveSettings(user.getId(), country, rows);
        return settings(user);
    }

    /** The providers TMDB knows in a country, for picking "my services", and the countries it covers. */
    public Catalog catalog(User user, String requestedCountry) {
        String country = country(user, requestedCountry);
        if (!tmdb.enabled()) {
            return new Catalog(false, country, List.of(), List.of());
        }
        try {
            Timed<List<String>> c = countries;
            if (c == null || !fresh(c.at(), props.catalogTtl())) {
                List<String> codes = new ArrayList<>();
                for (JsonNode r : tmdb.regions()) {
                    String code = r.path("iso_3166_1").asText("");
                    if (code.matches("[A-Z]{2}")) {
                        codes.add(code);
                    }
                }
                c = new Timed<>(codes.stream().sorted().toList(), clock.instant());
                countries = c;
            }
            Timed<List<WatchService>> p = catalogs.get(country);
            if (p == null || !fresh(p.at(), props.catalogTtl())) {
                List<JsonNode> items = new ArrayList<>();
                tmdb.catalog(country).forEach(items::add);
                items.sort(Comparator.comparingInt(n -> n.path("display_priorities").path(country)
                        .asInt(n.path("display_priority").asInt(999))));
                List<WatchService> list = items.stream().map(this::provider).filter(Optional::isPresent)
                        .map(o -> new WatchService(o.get().id(), o.get().name(), o.get().logoUrl())).toList();
                p = new Timed<>(list, clock.instant());
                catalogs.put(country, p);
            }
            return new Catalog(true, country, c.value(), p.value());
        } catch (TmdbWatchClient.TmdbUnavailableException e) {
            log.warn("Watch provider list unavailable: {}", e.getMessage());
            return new Catalog(false, country, List.of(), List.of());
        }
    }

    /** Asks TMDB and caches the answer; the compact form of every country, or empty when TMDB failed. */
    private Optional<JsonNode> fetch(String imdbId, Optional<TmdbRef> known) {
        try {
            Optional<TmdbRef> ref = known.or(() -> repo.syncedRef(imdbId)).or(() -> tmdb.find(imdbId));
            ObjectNode regions = ref.map(r -> compact(tmdb.providers(r))).orElseGet(json::createObjectNode);
            repo.save(imdbId, ref.orElse(null), json.writeValueAsString(regions));
            return Optional.of(regions);
        } catch (TmdbWatchClient.TmdbUnavailableException e) {
            log.warn("Watch providers for {} unavailable: {}", imdbId, e.getMessage());
            return Optional.empty();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not store watch providers", e);
        }
    }

    /** Keeps what the app shows: per country the link and the providers per group, ordered as TMDB ranks them. */
    ObjectNode compact(JsonNode results) {
        ObjectNode out = json.createObjectNode();
        for (Iterator<Map.Entry<String, JsonNode>> it = results.fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> country = it.next();
            if (!country.getKey().matches("[A-Z]{2}")) {
                continue;
            }
            ObjectNode region = json.createObjectNode();
            boolean any = false;
            for (Map.Entry<String, List<String>> group : GROUPS.entrySet()) {
                List<JsonNode> items = new ArrayList<>();
                group.getValue().forEach(key -> country.getValue().path(key).forEach(items::add));
                items.sort(Comparator.comparingInt(n -> n.path("display_priority").asInt(999)));
                ArrayNode arr = region.putArray(group.getKey());
                Set<Integer> seen = new java.util.HashSet<>();
                for (JsonNode n : items) {
                    provider(n).filter(p -> seen.add(p.id())).ifPresent(p -> {
                        ObjectNode o = arr.addObject();
                        o.put("id", p.id());
                        o.put("name", p.name());
                        if (p.logoUrl() != null) {
                            o.put("logo", p.logoUrl().substring(LOGO_BASE.length()));
                        }
                    });
                }
                any |= !arr.isEmpty();
            }
            String link = safeLink(country.getValue().path("link").asText(null));
            if (any) {
                if (link != null) {
                    region.put("link", link);
                }
                out.set(country.getKey(), region);
            }
        }
        return out;
    }

    /** A TMDB provider item ({@code provider_id}, {@code provider_name}, {@code logo_path}); empty when unusable. */
    private Optional<Provider> provider(JsonNode n) {
        int id = n.path("provider_id").asInt(0);
        String name = n.path("provider_name").asText("").strip();
        if (id <= 0 || name.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Provider(id, name.length() > 100 ? name.substring(0, 100) : name,
                logoUrl(n.path("logo_path").asText(null)), false));
    }

    private List<Provider> providers(JsonNode arr, Set<Integer> mine) {
        List<Provider> out = new ArrayList<>();
        for (JsonNode n : arr) {
            int id = n.path("id").asInt(0);
            String name = n.path("name").asText("");
            if (id > 0 && !name.isEmpty()) {
                out.add(new Provider(id, name, logoUrl(n.path("logo").asText(null)), mine.contains(id)));
            }
        }
        return out;
    }

    private static boolean streamsOn(JsonNode region, Set<Integer> mine) {
        for (String group : List.of("stream", "free")) {
            for (JsonNode n : region.path(group)) {
                if (mine.contains(n.path("id").asInt(0))) {
                    return true;
                }
            }
        }
        return false;
    }

    private Set<Integer> serviceIds(User user) {
        return repo.services(user.getId()).stream().map(WatchProviderRepository.ServiceRow::id)
                .collect(Collectors.toSet());
    }

    private JsonNode parse(String text) {
        if (text == null) {
            return json.createObjectNode();
        }
        try {
            return json.readTree(text);
        } catch (JsonProcessingException e) {
            return json.createObjectNode();
        }
    }

    private boolean fresh(Instant at) {
        return fresh(at, props.cacheTtl());
    }

    private boolean fresh(Instant at, java.time.Duration ttl) {
        return at.plus(ttl).isAfter(clock.instant());
    }

    static String logoUrl(String path) {
        return path != null && LOGO.matcher(path).matches() ? LOGO_BASE + path : null;
    }

    /** The path of a logo URL the app itself handed out; anything else is dropped. */
    static String logoPath(String url) {
        if (url == null || !url.startsWith(LOGO_BASE)) {
            return null;
        }
        String path = url.substring(LOGO_BASE.length());
        return LOGO.matcher(path).matches() ? path : null;
    }

    /** Only TMDB's own watch pages are linked. */
    static String safeLink(String link) {
        return link != null && link.startsWith(LINK_BASE) && link.length() <= 500 && !link.contains("\"")
                && !link.contains(" ") ? link : null;
    }
}
