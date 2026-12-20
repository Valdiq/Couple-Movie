package vladyslav.stasyshyn.couple_movie.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vladyslav.stasyshyn.couple_movie.dto.WatchGroupRequestResponse;
import vladyslav.stasyshyn.couple_movie.dto.WatchGroupResponse;
import vladyslav.stasyshyn.couple_movie.dto.RecommendationResponse;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.service.WatchGroupService;
import vladyslav.stasyshyn.couple_movie.translation.ContentLanguage;
import vladyslav.stasyshyn.couple_movie.translation.MovieLocalizer;

import vladyslav.stasyshyn.couple_movie.validation.InputBounds;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/group-watch")
@RequiredArgsConstructor
public class WatchGroupController {

    private final WatchGroupService groupService;
    private final MovieLocalizer localizer;

    @PostMapping
    public ResponseEntity<WatchGroupResponse> createGroup(
            @AuthenticationPrincipal User user,
            @RequestBody Map<String, String> payload) {
        String name = payload.get("name");
        name = name == null || name.isBlank() ? "New Watch Group"
                : InputBounds.maxLength(name.trim(), "Group name", InputBounds.MAX_GROUP_NAME);
        return ResponseEntity.ok(groupService.createGroup(user, name));
    }

    @PostMapping("/join/{groupKey}")
    public ResponseEntity<Map<String, String>> joinGroup(
            @AuthenticationPrincipal User user,
            @PathVariable("groupKey") String groupKey) {
        String msg = groupService.joinGroup(user, groupKey);
        return ResponseEntity.ok(Map.of("message", msg));
    }

    @GetMapping("/my-groups")
    public ResponseEntity<List<WatchGroupResponse>> getMyGroups(
            @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(groupService.getUserGroups(user));
    }

    @GetMapping("/{groupKey}")
    public ResponseEntity<WatchGroupResponse> getGroup(
            @AuthenticationPrincipal User user,
            @PathVariable("groupKey") String groupKey) {
        return ResponseEntity.ok(groupService.getGroupData(user, groupKey));
    }

    @PostMapping("/{groupKey}/movies")
    public ResponseEntity<WatchGroupResponse> addMovie(
            @AuthenticationPrincipal User user,
            @PathVariable("groupKey") String groupKey,
            @RequestBody Map<String, String> payload) {
        return ResponseEntity.ok(groupService.addMovie(user, groupKey,
                InputBounds.requiredText(payload.get("imdb_id"), "imdb_id", InputBounds.MAX_IMDB_ID)));
    }

    @DeleteMapping("/{groupKey}/movies/{imdbId}")
    public ResponseEntity<WatchGroupResponse> removeMovie(
            @AuthenticationPrincipal User user,
            @PathVariable("groupKey") String groupKey,
            @PathVariable("imdbId") String imdbId) {
        return ResponseEntity.ok(groupService.removeMovie(user, groupKey, imdbId));
    }

    @PutMapping("/{groupKey}/movies/{imdbId}")
    public ResponseEntity<String> rateOrStatusMovie(
            @AuthenticationPrincipal User user,
            @PathVariable("groupKey") String groupKey,
            @PathVariable("imdbId") String imdbId,
            @RequestBody Map<String, Object> payload) {
        groupService.rateOrStatusMovie(user, groupKey, imdbId, payload);
        return ResponseEntity.ok("Updated successfully");
    }

    @GetMapping("/requests")
    public ResponseEntity<List<WatchGroupRequestResponse>> getPendingRequests(
            @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(groupService.getPendingRequests(user));
    }

    @PostMapping("/requests/{requestId}/accept")
    public ResponseEntity<WatchGroupResponse> acceptRequest(
            @AuthenticationPrincipal User user,
            @PathVariable("requestId") Long requestId) {
        return ResponseEntity.ok(groupService.acceptRequest(user, requestId));
    }

    @PostMapping("/requests/{requestId}/reject")
    public ResponseEntity<Map<String, String>> rejectRequest(
            @AuthenticationPrincipal User user,
            @PathVariable("requestId") Long requestId) {
        groupService.rejectRequest(user, requestId);
        return ResponseEntity.ok(Map.of("message", "Request rejected successfully"));
    }

    @GetMapping("/invitations")
    public ResponseEntity<List<WatchGroupRequestResponse>> getMyInvitations(
            @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(groupService.getMyInvitations(user));
    }

    @PostMapping("/invitations/{requestId}/accept")
    public ResponseEntity<WatchGroupResponse> acceptInvitation(
            @AuthenticationPrincipal User user,
            @PathVariable("requestId") Long requestId) {
        return ResponseEntity.ok(groupService.acceptInvitation(user, requestId));
    }

    @PostMapping("/invitations/{requestId}/decline")
    public ResponseEntity<Map<String, String>> declineInvitation(
            @AuthenticationPrincipal User user,
            @PathVariable("requestId") Long requestId) {
        groupService.declineInvitation(user, requestId);
        return ResponseEntity.ok(Map.of("message", "Invitation declined successfully"));
    }

    @PostMapping("/invite-username")
    public ResponseEntity<WatchGroupResponse> inviteByUsername(
            @AuthenticationPrincipal User user,
            @RequestBody Map<String, String> payload) {
        String username = InputBounds.requiredText(payload.get("username"), "username", InputBounds.MAX_USERNAME);
        return ResponseEntity.ok(groupService.inviteByUsername(user, username));
    }

    @DeleteMapping("/{groupKey}/members/{userId}")
    public ResponseEntity<WatchGroupResponse> removeMember(
            @AuthenticationPrincipal User user,
            @PathVariable("groupKey") String groupKey,
            @PathVariable("userId") Long userId) {
        return ResponseEntity.ok(groupService.removeMember(user, groupKey, userId));
    }

    @PostMapping("/{groupKey}/leave")
    public ResponseEntity<Map<String, String>> leaveGroup(
            @AuthenticationPrincipal User user,
            @PathVariable("groupKey") String groupKey) {
        groupService.leaveGroup(user, groupKey);
        return ResponseEntity.ok(Map.of("message", "Left group successfully"));
    }

    @GetMapping("/{groupKey}/recommendations")
    public ResponseEntity<RecommendationResponse> getGroupRecommendations(
            @AuthenticationPrincipal User user,
            @PathVariable("groupKey") String groupKey) {
        return ResponseEntity.ok(localizer.recommendations(groupService.getGroupRecommendations(user, groupKey),
                ContentLanguage.current()));
    }
}
