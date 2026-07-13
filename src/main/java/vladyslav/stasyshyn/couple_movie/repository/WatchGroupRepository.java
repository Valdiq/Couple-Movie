package vladyslav.stasyshyn.couple_movie.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroup;

import java.util.List;
import java.util.Optional;

@Repository
public interface WatchGroupRepository extends JpaRepository<WatchGroup, Long> {
    Optional<WatchGroup> findByGroupKey(String groupKey);
    List<WatchGroup> findByOwnerId(Long ownerId);
}
