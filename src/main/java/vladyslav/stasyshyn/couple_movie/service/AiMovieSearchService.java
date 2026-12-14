package vladyslav.stasyshyn.couple_movie.service;

import lombok.RequiredArgsConstructor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import vladyslav.stasyshyn.couple_movie.dto.SearchPageResponse;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.SubscriptionLimitExceededException;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@ConditionalOnProperty(name = "app.ai.enabled", havingValue = "true", matchIfMissing = false)
@RequiredArgsConstructor
public class AiMovieSearchService {

    private final VectorStore vectorStore;
    private final MovieRepository movieRepository;
    private final UserRepository userRepository;

    public SearchPageResponse search(String query, int page, int size, User user) {
        if (user.getSubscriptionPlan() == SubscriptionPlan.FREE) {
            if (user.getLastAiSearchDate() != null && user.getLastAiSearchDate().equals(LocalDate.now())) {
                if (user.getAiSearchPromptsToday() >= 2) {
                    throw new SubscriptionLimitExceededException("Free plan limit reached. Upgrade to Pro for unlimited AI searches.");
                }
            } else {
                user.setAiSearchPromptsToday(0);
                user.setLastAiSearchDate(LocalDate.now());
            }
            user.setAiSearchPromptsToday(user.getAiSearchPromptsToday() + 1);
            userRepository.save(user);
        }

        int poolSize = 1000;

        List<Document> documents = vectorStore.similaritySearch(
                SearchRequest.builder().query(query).topK(poolSize).build()
        );

        List<String> imdbIds = documents.stream()
                .map(doc -> (String) doc.getMetadata().get("imdb_id"))
                .filter(Objects::nonNull)
                .collect(Collectors.toList());

        if (imdbIds.isEmpty()) {
            return new SearchPageResponse(List.of(), 0, page, size);
        }

        List<Movie> allFoundMovies = movieRepository.findByImdbIdIn(imdbIds);

        Map<String, Movie> movieMap = allFoundMovies.stream()
                .collect(Collectors.toMap(Movie::getImdbId, m -> m));

        List<Movie> validMovies = new ArrayList<>();
        for (String id : imdbIds) {
            if (movieMap.containsKey(id)) {
                validMovies.add(movieMap.get(id));
            }
        }

        validMovies.sort((m1, m2) -> {
            long votes1 = parseVotes(m1.getImdbVotes());
            long votes2 = parseVotes(m2.getImdbVotes());
            return Long.compare(votes2, votes1);
        });

        int start = Math.min(page * size, validMovies.size());
        int end = Math.min((page + 1) * size, validMovies.size());
        List<Movie> pageContent = validMovies.subList(start, end);

        return new SearchPageResponse(
                pageContent,
                validMovies.size(),
                page,
                size
        );
    }

    private long parseVotes(String votesStr) {
        if (votesStr == null || votesStr.equalsIgnoreCase("N/A") || votesStr.isEmpty()) return 0L;
        try {
            return Long.parseLong(votesStr.replace(",", ""));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }
}
