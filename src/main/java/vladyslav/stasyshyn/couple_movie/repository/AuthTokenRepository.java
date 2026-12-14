package vladyslav.stasyshyn.couple_movie.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import vladyslav.stasyshyn.couple_movie.entity.AuthToken;

import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public interface AuthTokenRepository extends JpaRepository<AuthToken, Long> {
    Optional<AuthToken> findByToken(String token);

    /** Deletes one token and says whether this call did it; makes single use atomic. */
    @Modifying
    @Query("delete from AuthToken t where t.id = :id")
    int deleteByIdReturningCount(@Param("id") Long id);

    @Modifying
    @Query("delete from AuthToken t where t.type = :type and t.expiresAt < :now")
    int deleteExpired(@Param("type") AuthToken.TokenType type, @Param("now") LocalDateTime now);
}
