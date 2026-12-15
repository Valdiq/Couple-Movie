package vladyslav.stasyshyn.couple_movie.history;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

public interface HistoryImportRepository extends JpaRepository<HistoryImport, UUID> {

    /** The user's own import, locked so two confirms of the same preview run one after the other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select h from HistoryImport h where h.id = :id and h.userId = :userId")
    Optional<HistoryImport> findOwnForUpdate(@Param("id") UUID id, @Param("userId") Long userId);

    @Modifying
    @Query("delete from HistoryImport h where h.userId = :userId and h.createdAt < :before")
    int deleteOlderThan(@Param("userId") Long userId, @Param("before") LocalDateTime before);
}
