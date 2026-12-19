package vladyslav.stasyshyn.couple_movie.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.UnauthorizedException;
import vladyslav.stasyshyn.couple_movie.vote.GroupVoteService;

/**
 * F-11: group voting night (ranked choice). Only members of the group see or touch its votes (404 for anyone else);
 * a ballot is only ever returned to its author.
 */
@RestController
@RequestMapping("/api/v1/group-votes")
@RequiredArgsConstructor
public class GroupVoteController {

    private final GroupVoteService votes;

    /** The group's open vote and its last results. */
    @GetMapping("/groups/{groupId}")
    public ResponseEntity<GroupVoteService.View> group(@AuthenticationPrincipal User user,
                                                       @PathVariable("groupId") long groupId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(votes.group(signedIn(user), groupId));
    }

    /** Body {@code {"candidates":[{"imdbId":"tt..","source":"LIST|MATCH|SURPRISE|SEARCH"}], "deadlineMinutes":120}}. */
    @PostMapping("/groups/{groupId}")
    public ResponseEntity<GroupVoteService.VoteView> start(@AuthenticationPrincipal User user,
                                                           @PathVariable("groupId") long groupId,
                                                           @RequestBody(required = false) GroupVoteService.StartRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(votes.start(signedIn(user), groupId, body));
    }

    @GetMapping("/{voteId}")
    public ResponseEntity<GroupVoteService.VoteView> get(@AuthenticationPrincipal User user,
                                                         @PathVariable("voteId") long voteId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(votes.get(signedIn(user), voteId));
    }

    /** Body {@code {"ranking":["tt..","tt.."]}}, first choice first; can be changed until the vote closes. */
    @PostMapping("/{voteId}/ballot")
    public ResponseEntity<GroupVoteService.VoteView> ballot(@AuthenticationPrincipal User user,
                                                            @PathVariable("voteId") long voteId,
                                                            @RequestBody(required = false) GroupVoteService.BallotRequest body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(votes.ballot(signedIn(user), voteId, body));
    }

    /** The starter or the host ends the open vote without a result. */
    @PostMapping("/{voteId}/cancel")
    public ResponseEntity<GroupVoteService.VoteView> cancel(@AuthenticationPrincipal User user,
                                                            @PathVariable("voteId") long voteId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(votes.cancel(signedIn(user), voteId));
    }

    private static User signedIn(User user) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return user;
    }
}
