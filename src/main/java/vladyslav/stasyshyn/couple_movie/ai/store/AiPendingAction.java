package vladyslav.stasyshyn.couple_movie.ai.store;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/** IMP-16: an "add to list" the model proposed; only the user's confirmation carries it out. */
@Entity
@Table(name = "ai_pending_actions")
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class AiPendingAction {

    public enum TargetList { FAVORITES, COUPLE, GROUP }

    public enum Status { PENDING, CONFIRMED, DECLINED }

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "conversation_id")
    private UUID conversationId;

    @Column(name = "imdb_id", nullable = false, length = 20)
    private String imdbId;

    @Column(nullable = false)
    private String title;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_list", nullable = false, length = 16)
    private TargetList targetList;

    @Column(name = "group_key")
    private String groupKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Status status;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;
}
