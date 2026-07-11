package vladyslav.stasyshyn.couple_movie.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMovieRating;

import java.util.List;
import java.util.Optional;

@Repository
public interface WatchGroupMovieRatingRepository extends JpaRepository<WatchGroupMovieRating, Long> {
    List<WatchGroupMovieRating> findByGroupMovieId(Long groupMovieId);
    Optional<WatchGroupMovieRating> findByGroupMovieIdAndUserId(Long groupMovieId, Long userId);
}
