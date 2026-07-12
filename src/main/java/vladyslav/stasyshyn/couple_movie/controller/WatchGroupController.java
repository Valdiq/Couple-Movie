package vladyslav.stasyshyn.couple_movie.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vladyslav.stasyshyn.couple_movie.dto.WatchGroupResponse;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.service.WatchGroupService;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/group-watch")
@RequiredArgsConstructor
public class WatchGroupController {

    private final WatchGroupService groupService;

    @PostMapping
    public ResponseEntity<WatchGroupResponse> createGroup(
            @AuthenticationPrincipal User user,
            @RequestBody Map<String, String> payload) {
        String name = payload.getOrDefault("name", "New Watch Group");
        return ResponseEntity.ok(groupService.createGroup(user, name));
    }

    @PostMapping("/join/{groupKey}")
    public ResponseEntity<WatchGroupResponse> joinGroup(
            @AuthenticationPrincipal User user,
            @PathVariable("groupKey") String groupKey) {
        return ResponseEntity.ok(groupService.joinGroup(user, groupKey));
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
        return ResponseEntity.ok(groupService.addMovie(user, groupKey, payload.get("imdb_id")));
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
}
