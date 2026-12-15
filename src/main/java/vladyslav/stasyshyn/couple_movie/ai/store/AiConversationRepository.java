package vladyslav.stasyshyn.couple_movie.ai.store;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AiConversationRepository extends JpaRepository<AiConversation, UUID> {

    Optional<AiConversation> findByIdAndUserId(UUID id, Long userId);

    List<AiConversation> findByUserIdOrderByUpdatedAtDesc(Long userId, Pageable page);
}
