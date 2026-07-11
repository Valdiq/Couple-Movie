package vladyslav.stasyshyn.couple_movie.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMember;

import java.util.List;
import java.util.Optional;

@Repository
public interface WatchGroupMemberRepository extends JpaRepository<WatchGroupMember, Long> {
    List<WatchGroupMember> findByGroupId(Long groupId);
    Optional<WatchGroupMember> findByGroupIdAndUserId(Long groupId, Long userId);
    List<WatchGroupMember> findByUserId(Long userId);
    long countByGroupId(Long groupId);
}
