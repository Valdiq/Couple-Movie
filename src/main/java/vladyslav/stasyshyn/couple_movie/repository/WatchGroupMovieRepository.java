package vladyslav.stasyshyn.couple_movie.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMovie;

import java.util.List;
import java.util.Optional;

@Repository
public interface WatchGroupMovieRepository extends JpaRepository<WatchGroupMovie, Long> {
    List<WatchGroupMovie> findByGroupId(Long groupId);
    Optional<WatchGroupMovie> findByGroupIdAndImdbId(Long groupId, String imdbId);
    void deleteByGroupIdAndImdbId(Long groupId, String imdbId);
}
