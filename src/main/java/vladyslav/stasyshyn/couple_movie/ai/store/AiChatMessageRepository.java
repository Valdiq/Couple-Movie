package vladyslav.stasyshyn.couple_movie.ai.store;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AiChatMessageRepository extends JpaRepository<AiChatMessage, Long> {

    List<AiChatMessage> findByConversationIdOrderByIdAsc(UUID conversationId);
}
