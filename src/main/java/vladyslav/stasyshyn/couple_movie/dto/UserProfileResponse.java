package vladyslav.stasyshyn.couple_movie.dto;

import vladyslav.stasyshyn.couple_movie.entity.User;

import java.time.LocalDate;
import java.time.ZoneOffset;

public record UserProfileResponse(
        Long id,
        String email,
        String firstname,
        String lastname,
        String full_name,
        String role,
        String avatar_url,
        String username,
        String created_date,
        boolean is_verified,
        Long partner_id,
        String subscriptionPlan,
        Integer aiSearchPromptsToday,
        Integer surpriseMeRollsToday) {
    public static UserProfileResponse fromUser(User user) {
        String fName = user.getFirstName() != null ? user.getFirstName() : "";
        String lName = user.getLastName() != null ? user.getLastName() : "";

        return new UserProfileResponse(
                user.getId(),
                user.getEmail(),
                fName,
                lName,
                (fName + " " + lName).trim(),
                user.getRole().name(),
                user.getAvatarUrl(),
                user.getDisplayUsername(),
                user.getCreatedDate() != null ? user.getCreatedDate().toString() : null,
                user.isVerified(),
                user.getPartnerId(),
                user.getSubscriptionPlan() != null ? user.getSubscriptionPlan().name() : "FREE",
                // IMP-08: yesterday's count is not today's usage (days are UTC, like the limit check).
                countFor(user.getAiSearchPromptsToday(), user.getLastAiSearchDate()),
                countFor(user.getSurpriseMeRollsToday(), user.getLastSurpriseMeDate()));
    }

    private static int countFor(Integer count, LocalDate day) {
        return count != null && LocalDate.now(ZoneOffset.UTC).equals(day) ? count : 0;
    }
}
