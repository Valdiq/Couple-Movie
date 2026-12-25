package vladyslav.stasyshyn.couple_movie.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.safety.AiChatSwitch;
import vladyslav.stasyshyn.couple_movie.safety.SafetyLog;
import vladyslav.stasyshyn.couple_movie.safety.UserSafetyService;

/** The owner's "Users and safety" tab. ADMIN only (also enforced in {@code SecurityConfiguration} for /api/admin/**). */
@RestController
@RequestMapping("/api/admin/safety")
@PreAuthorize("hasAuthority('ADMIN')")
@RequiredArgsConstructor
public class SafetyAdminController {

    public record PauseRequest(@Min(1) @Max(365) Integer days) {
    }

    public record AiChatState(@NotNull Boolean on) {
    }

    private final UserSafetyService safety;
    private final AiChatSwitch aiChat;

    @GetMapping("/users")
    public ResponseEntity<UserSafetyService.Page> users(@RequestParam(name = "query", defaultValue = "") String query,
                                                        @RequestParam(name = "page", defaultValue = "0") int page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(safety.list(query, page));
    }

    /** Without {@code days} the pause lasts until it is undone. */
    @PostMapping("/users/{userId}/pause")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void pause(@AuthenticationPrincipal User admin, @PathVariable("userId") long userId,
                      @Valid @RequestBody PauseRequest request) {
        safety.pause(admin, userId, request.days());
    }

    @PostMapping("/users/{userId}/ban")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void ban(@AuthenticationPrincipal User admin, @PathVariable("userId") long userId) {
        safety.ban(admin, userId);
    }

    @PostMapping("/users/{userId}/restore")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void restore(@AuthenticationPrincipal User admin, @PathVariable("userId") long userId) {
        safety.restore(admin, userId);
    }

    @GetMapping("/ai-chat")
    public ResponseEntity<AiChatState> aiChat() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new AiChatState(aiChat.isOn()));
    }

    @PutMapping("/ai-chat")
    public AiChatState setAiChat(@AuthenticationPrincipal User admin, @Valid @RequestBody AiChatState state) {
        aiChat.set(state.on());
        SafetyLog.aiSwitch(state.on(), admin.getId());
        return state;
    }
}
