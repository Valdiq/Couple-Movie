package vladyslav.stasyshyn.couple_movie.service;

import lombok.RequiredArgsConstructor;
import org.hibernate.Hibernate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.entity.EmotionGenreMap;
import vladyslav.stasyshyn.couple_movie.repository.EmotionGenreMapRepository;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class EmotionGenreService {

    private final EmotionGenreMapRepository repository;

    @Transactional(readOnly = true)
    public List<String> getGenresForEmotion(String emotion) {
        try {
            Optional<EmotionGenreMap> mapping = repository.findByEmotion(emotion.toLowerCase());
            // Copied inside the transaction: the genres are a lazy collection and there is no open-session-in-view
            // (F-01), so reading them later failed with LazyInitializationException (a 500 on by-emotions).
            return mapping.map(EmotionGenreMap::getGenres)
                    .map(genres -> genres.stream().filter(Objects::nonNull).toList()).orElse(Collections.emptyList());
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    @Transactional(readOnly = true)
    public List<EmotionGenreMap> getAllMappings() {
        List<EmotionGenreMap> all = repository.findAll();
        all.forEach(m -> Hibernate.initialize(m.getGenres()));
        return all;
    }
}
