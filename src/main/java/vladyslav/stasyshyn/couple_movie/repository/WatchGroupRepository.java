package vladyslav.stasyshyn.couple_movie.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroup;

import java.util.List;
import java.util.Optional;

@Repository
public interface WatchGroupRepository extends JpaRepository<WatchGroup, Long> {
    Optional<WatchGroup> findByGroupKey(String groupKey);
    List<WatchGroup> findByOwnerId(Long ownerId);

    /** IMP-08: loads the group with a row lock (SELECT ... FOR UPDATE) until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from WatchGroup g where g.id = :id")
    Optional<WatchGroup> findByIdForUpdate(@Param("id") Long id);
}
