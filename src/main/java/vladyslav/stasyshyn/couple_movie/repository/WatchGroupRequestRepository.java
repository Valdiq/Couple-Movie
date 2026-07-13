package vladyslav.stasyshyn.couple_movie.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupRequest;
import vladyslav.stasyshyn.couple_movie.model.RequestStatus;

import java.util.List;
import java.util.Optional;

@Repository
public interface WatchGroupRequestRepository extends JpaRepository<WatchGroupRequest, Long> {
    List<WatchGroupRequest> findByGroupIdAndStatus(Long groupId, RequestStatus status);
    List<WatchGroupRequest> findByGroupIdAndStatusAndInvitedByOwner(Long groupId, RequestStatus status, Boolean invitedByOwner);
    List<WatchGroupRequest> findByUserIdAndStatusAndInvitedByOwner(Long userId, RequestStatus status, Boolean invitedByOwner);
    Optional<WatchGroupRequest> findByGroupIdAndUserIdAndStatus(Long groupId, Long userId, RequestStatus status);
    List<WatchGroupRequest> findByGroupId(Long groupId);
}
