package vladyslav.stasyshyn.couple_movie.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.entity.Movie;

import java.util.List;

@Repository
public interface MovieRepository extends JpaRepository<Movie, String> {

    List<Movie> findByImdbIdIn(List<String> imdbIds);

    @Query("SELECT m.poster FROM Movie m WHERE m.imdbId = :imdbId")
    String findPosterByImdbId(@Param("imdbId") String imdbId);

    @Modifying
    @Transactional
    @Query("UPDATE Movie m SET m.poster = :poster WHERE m.imdbId = :imdbId")
    void updatePoster(@Param("imdbId") String imdbId, @Param("poster") String poster);

}
