package vladyslav.stasyshyn.couple_movie.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import vladyslav.stasyshyn.couple_movie.ai.AiChatService;
import vladyslav.stasyshyn.couple_movie.ai.PendingActionService;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * IMP-16: AI chat v2 ("decide together"). Signed-in users only (security config); every conversation and
 * proposal is looked up by id <em>and</em> owner, so another user's ids answer 404.
 */
@RestController
@RequestMapping("/api/v1/ai/chat")
@RequiredArgsConstructor
public class AiChatController {

    private final AiChatService chatService;
    private final PendingActionService actionService;

    /** @param conversationId optional; omitted for a new conversation (its id comes in the first "meta" event) */
    public record ChatRequest(String message, String conversationId) {
    }

    /** Streams the answer as Server-Sent Events: meta, token*, card*, action*, then done or error. */
    // No "produces": refusals before the stream opens are problem+json, the stream itself is text/event-stream.
    @PostMapping("/stream")
    public SseEmitter stream(@AuthenticationPrincipal User user, @RequestBody ChatRequest request, Locale locale) {
        return chatService.stream(user, request.message(), request.conversationId(), locale);
    }

    @GetMapping("/conversations")
    public List<Map<String, Object>> conversations(@AuthenticationPrincipal User user) {
        return chatService.list(user);
    }

    @GetMapping("/conversations/{conversationId}")
    public Map<String, Object> conversation(@AuthenticationPrincipal User user, @PathVariable String conversationId,
                                            Locale locale) {
        return chatService.get(user, conversationId, locale);
    }

    @DeleteMapping("/conversations/{conversationId}")
    public ResponseEntity<Void> deleteConversation(@AuthenticationPrincipal User user, @PathVariable String conversationId) {
        chatService.delete(user, conversationId);
        return ResponseEntity.noContent().build();
    }

    /** The user's explicit "yes" to a proposed "add to list"; the only way the chat changes a list. */
    @PostMapping("/actions/{actionId}/confirm")
    public Map<String, String> confirm(@AuthenticationPrincipal User user, @PathVariable String actionId) {
        return actionService.confirm(user, uuid(actionId));
    }

    @PostMapping("/actions/{actionId}/decline")
    public Map<String, String> decline(@AuthenticationPrincipal User user, @PathVariable String actionId) {
        return actionService.decline(user, uuid(actionId));
    }

    private static UUID uuid(String id) {
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            throw new ResourceNotFoundException("Suggestion not found");
        }
    }
}
