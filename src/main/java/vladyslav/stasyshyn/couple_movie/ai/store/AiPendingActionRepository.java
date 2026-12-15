package vladyslav.stasyshyn.couple_movie.ai.store;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

public interface AiPendingActionRepository extends JpaRepository<AiPendingAction, UUID> {

    Optional<AiPendingAction> findByIdAndUserId(UUID id, Long userId);

    /** Moves a still-valid proposal of this user out of PENDING; 0 when it is not pending, expired or not theirs. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update AiPendingAction a set a.status = :status where a.id = :id and a.userId = :userId "
            + "and a.status = vladyslav.stasyshyn.couple_movie.ai.store.AiPendingAction.Status.PENDING and a.expiresAt > :now")
    int resolve(@Param("id") UUID id, @Param("userId") Long userId,
                @Param("status") AiPendingAction.Status status, @Param("now") LocalDateTime now);
}
