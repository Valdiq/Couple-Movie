package vladyslav.stasyshyn.couple_movie.dto;

import vladyslav.stasyshyn.couple_movie.entity.CoupleRequest;

import java.time.LocalDateTime;

/** A couple invitation without the receiver's email or the sender's private fields (IMP-03, D-04). */
public record CoupleInviteResponse(Long id, PublicUserResponse sender, String status, LocalDateTime createdAt) {
    public static CoupleInviteResponse fromRequest(CoupleRequest request) {
        return new CoupleInviteResponse(request.getId(), PublicUserResponse.fromUser(request.getSender()),
                request.getStatus().name(), request.getCreatedAt());
    }
}
