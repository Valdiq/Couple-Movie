package vladyslav.stasyshyn.couple_movie.history;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.ApiException;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.limits.EntitlementService;
import vladyslav.stasyshyn.couple_movie.repository.UserFavoriteRepository;
import vladyslav.stasyshyn.couple_movie.skips.SkipService;
import vladyslav.stasyshyn.couple_movie.service.FavoritesService;
import vladyslav.stasyshyn.couple_movie.service.FavoritesService.ImportOutcome;
import vladyslav.stasyshyn.couple_movie.service.FavoritesService.ImportedFilm;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * F-04: import from Letterboxd or IMDb in two steps. {@link #preview} parses and matches the file and keeps the
 * result for {@link HistoryImportProperties#previewTtl()}; {@link #confirm} writes it through
 * {@link FavoritesService#importFilms}, so plan limits apply. A confirmed preview returns its stored result when it
 * is confirmed again, and films already in the list are never duplicated, so re-importing is safe.
 */
@Service
public class HistoryImportService {

    static final int MATCHED_SAMPLE = 100;
    static final int NOT_FOUND_SAMPLE = 200;

    private final HistoryFileParser parser;
    private final HistoryMatcher matcher;
    private final HistoryImportRepository imports;
    private final FavoritesService favorites;
    private final UserFavoriteRepository favoriteRows;
    private final EntitlementService entitlements;
    private final HistoryImportProperties properties;
    private final ObjectMapper json;
    private final SkipService skips;

    public HistoryImportService(HistoryMatcher matcher, HistoryImportRepository imports, FavoritesService favorites,
                                UserFavoriteRepository favoriteRows, EntitlementService entitlements,
                                HistoryImportProperties properties, ObjectMapper json, SkipService skips) {
        this.parser = new HistoryFileParser(properties);
        this.matcher = matcher;
        this.imports = imports;
        this.favorites = favorites;
        this.favoriteRows = favoriteRows;
        this.entitlements = entitlements;
        this.properties = properties;
        this.json = json;
        this.skips = skips;
    }

    public record Totals(int rows, int invalid, int films, int matched, int ambiguous, int notFound,
                         int alreadyInList, int newFilms) {
    }

    /** @param favoritesLimit null = unlimited; {@code room} is how many new films fit (null = all) */
    public record PlanInfo(Integer favoritesLimit, int inList, Integer room) {
    }

    /** {@code matched} and {@code notFound} are samples; {@code ambiguous} is complete. */
    public record Preview(UUID id, List<String> sources, List<String> files, Totals totals, PlanInfo plan,
                          List<HistoryEntry> matched, List<HistoryEntry> ambiguous, List<HistoryEntry> notFound) {
    }

    /** @param notImported films that were not found or were left unpicked */
    public record Result(int added, int updated, int unchanged, int skippedByLimit, Integer favoritesLimit,
                         int notImported, List<String> skippedTitles) {
    }

    record Stored(List<String> sources, List<String> files, int rows, int invalid,
                          List<HistoryEntry> entries) {
    }

    @Transactional
    public Preview preview(User user, byte[] content, String fileName) {
        HistoryFileParser.Parsed parsed = parser.parse(content, fileName);
        List<HistoryEntry> entries = matcher.match(parsed.rows());

        imports.deleteOlderThan(user.getId(), now().minus(properties.previewTtl()));
        Stored stored = new Stored(List.copyOf(parsed.sources()), parsed.files(), parsed.rows().size(),
                parsed.invalidRows(), entries);
        HistoryImport saved = imports.save(HistoryImport.builder()
                .id(UUID.randomUUID())
                .userId(user.getId())
                .status(HistoryImport.PREVIEW)
                .payload(write(stored))
                .createdAt(now())
                .build());

        Set<String> inList = new HashSet<>(favoriteRows.findImdbIdsByUser(user));
        List<HistoryEntry> matched = entries.stream().filter(HistoryEntry::isMatched).toList();
        List<HistoryEntry> ambiguous = entries.stream().filter(HistoryEntry::isAmbiguous).toList();
        List<HistoryEntry> notFound = entries.stream().filter(e -> !e.isMatched() && !e.isAmbiguous()).toList();
        long already = matched.stream().map(HistoryEntry::imdbId).distinct().filter(inList::contains).count();
        int newFilms = (int) (matched.stream().map(HistoryEntry::imdbId).distinct().count() - already);
        Integer limit = entitlements.favoritesLimit(user);
        Integer room = limit == null ? null : Math.max(0, limit - inList.size());

        return new Preview(saved.getId(), stored.sources(), stored.files(),
                new Totals(stored.rows(), stored.invalid(), entries.size(), matched.size(), ambiguous.size(),
                        notFound.size(), (int) already, newFilms),
                new PlanInfo(limit, inList.size(), room),
                matched.stream().limit(MATCHED_SAMPLE).toList(), ambiguous,
                notFound.stream().limit(NOT_FOUND_SAMPLE).toList());
    }

    /**
     * @param choices entry id to the picked IMDb id, for ambiguous films only; a missing or blank pick skips it
     */
    @Transactional
    public Result confirm(User user, UUID id, Map<String, String> choices) {
        HistoryImport row = imports.findOwnForUpdate(id, user.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Import not found"));
        if (HistoryImport.APPLIED.equals(row.getStatus())) {
            return read(row.getResult(), new TypeReference<>() {
            });
        }
        if (row.getCreatedAt().isBefore(now().minus(properties.previewTtl()))) {
            throw new ApiException(HttpStatus.GONE, "IMPORT_EXPIRED",
                    "This preview has expired. Upload the file again.");
        }
        Stored stored = read(row.getPayload(), new TypeReference<>() {
        });
        Map<Integer, HistoryEntry> byId = new HashMap<>();
        stored.entries().forEach(e -> byId.put(e.id(), e));

        Map<String, ImportedFilm> films = new LinkedHashMap<>();
        Map<String, String> titles = new HashMap<>();
        int picked = 0;
        for (HistoryEntry e : stored.entries()) {
            if (e.isMatched()) {
                add(films, titles, e, e.imdbId(), e.matchedTitle());
            }
        }
        for (Map.Entry<String, String> choice : (choices == null ? Map.<String, String>of() : choices).entrySet()) {
            if (choice.getValue() == null || choice.getValue().isBlank()) {
                continue;
            }
            HistoryEntry e = byId.get(parseId(choice.getKey()));
            HistoryEntry.Option option = e == null || !e.isAmbiguous() ? null : e.options().stream()
                    .filter(o -> o.imdbId().equals(choice.getValue())).findFirst().orElse(null);
            if (option == null) {
                throw new BadRequestException("IMPORT_INVALID_CHOICE", "A picked film is not one of the options.");
            }
            add(films, titles, e, option.imdbId(), option.title());
            picked++;
        }

        ImportOutcome outcome = favorites.importFilms(user, List.copyOf(films.values()));
        // F-09: low ratings teach the recommendations what to show less of, also for films the plan cap left out.
        Map<String, Double> ratings = new HashMap<>();
        films.values().forEach(f -> ratings.put(f.imdbId(), f.rating()));
        skips.recordLowRatings(user.getId(), ratings);
        int matchedCount = (int) stored.entries().stream().filter(HistoryEntry::isMatched).count();
        Result result = new Result(outcome.added(), outcome.updated(), outcome.unchanged(), outcome.skippedByLimit(),
                outcome.favoritesLimit(), stored.entries().size() - matchedCount - picked,
                outcome.skippedImdbIds().stream().map(titles::get).toList());
        row.setStatus(HistoryImport.APPLIED);
        row.setResult(write(result));
        row.setAppliedAt(now());
        imports.save(row);
        return result;
    }

    /** Two rows can point at one film (an IMDb id and a picked title): seen wins, the later rating wins. */
    private static void add(Map<String, ImportedFilm> films, Map<String, String> titles, HistoryEntry e,
                            String imdbId, String title) {
        ImportedFilm prev = films.get(imdbId);
        boolean watched = e.watched() || (prev != null && prev.watched());
        Double rating = e.rating() != null ? e.rating() : prev == null ? null : prev.rating();
        LocalDate seenOn = e.seenOn() != null ? e.seenOn() : prev == null ? null : prev.seenOn();
        films.put(imdbId, new ImportedFilm(imdbId, watched, rating, seenOn));
        titles.putIfAbsent(imdbId, title);
    }

    private static int parseId(String key) {
        try {
            return Integer.parseInt(key);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Import could not be stored", e);
        }
    }

    private <T> T read(String text, TypeReference<T> type) {
        try {
            return json.readValue(text, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored import could not be read", e);
        }
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}
