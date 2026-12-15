package vladyslav.stasyshyn.couple_movie.ai;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.ai.store.AiPendingAction;
import vladyslav.stasyshyn.couple_movie.ai.store.AiPendingAction.Status;
import vladyslav.stasyshyn.couple_movie.ai.store.AiPendingAction.TargetList;
import vladyslav.stasyshyn.couple_movie.ai.store.AiPendingActionRepository;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.ConflictException;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.service.CoupleMovieService;
import vladyslav.stasyshyn.couple_movie.service.FavoritesService;
import vladyslav.stasyshyn.couple_movie.service.WatchGroupService;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * IMP-16: "add to list" needs the user's explicit confirmation. The model can only create a proposal; the
 * user's Confirm button calls {@link #confirm}, which adds the film through the normal list services (plan
 * limits, membership checks and all), once, and only for the user who owns the proposal.
 */
@Service
@RequiredArgsConstructor
public class PendingActionService {

    private final AiPendingActionRepository repository;
    private final AiChatProperties props;
    private final FavoritesService favoritesService;
    private final CoupleMovieService coupleMovieService;
    private final WatchGroupService watchGroupService;

    public ChatEvent.ProposedAction propose(Long userId, String conversationId, String imdbId, String title,
                                            TargetList list, String groupKey) {
        LocalDateTime now = now();
        AiPendingAction action = new AiPendingAction(UUID.randomUUID(), userId,
                conversationId == null ? null : UUID.fromString(conversationId), imdbId,
                title.length() > 255 ? title.substring(0, 255) : title, list, groupKey, Status.PENDING,
                now, now.plus(props.actionTtl()));
        repository.save(action);
        return view(action);
    }

    /** Adds the film; 404 for someone else's or unknown proposal, 409 when already answered or expired. */
    @Transactional
    public Map<String, String> confirm(User user, UUID id) {
        AiPendingAction action = claim(user, id, Status.CONFIRMED);
        switch (action.getTargetList()) {
            case FAVORITES -> favoritesService.addFavorite(user, Map.of("imdb_id", action.getImdbId()));
            case COUPLE -> coupleMovieService.addMovie(user, Map.of("imdb_id", action.getImdbId()));
            case GROUP -> watchGroupService.addMovie(user, action.getGroupKey(), action.getImdbId());
        }
        return Map.of("status", "added", "message", "Added " + action.getTitle() + " to " + label(action.getTargetList()) + ".");
    }

    @Transactional
    public Map<String, String> decline(User user, UUID id) {
        claim(user, id, Status.DECLINED);
        return Map.of("status", "declined", "message", "Okay, nothing was added.");
    }

    private AiPendingAction claim(User user, UUID id, Status status) {
        AiPendingAction action = repository.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Suggestion not found"));
        if (repository.resolve(id, user.getId(), status, now()) == 0) {
            throw new ConflictException("SUGGESTION_EXPIRED", "This suggestion was already answered or has expired. Ask the chat again.");
        }
        return action;
    }

    static ChatEvent.ProposedAction view(AiPendingAction a) {
        return new ChatEvent.ProposedAction(a.getId().toString(), a.getImdbId(), a.getTitle(),
                a.getTargetList().name().toLowerCase(Locale.ROOT), label(a.getTargetList()));
    }

    static String label(TargetList list) {
        return switch (list) {
            case FAVORITES -> "your favourites";
            case COUPLE -> "your couple list";
            case GROUP -> "your group's list";
        };
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}
