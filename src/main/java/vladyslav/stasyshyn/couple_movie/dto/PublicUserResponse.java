package vladyslav.stasyshyn.couple_movie.dto;

import vladyslav.stasyshyn.couple_movie.entity.User;

/**
 * What one user may see about another (partner, invite sender, group member).
 * No email, password hash, Google ID, Stripe IDs or authorities (IMP-03, D-04).
 */
public record PublicUserResponse(Long id, String username, String firstName, String lastName, String avatarUrl) {
    public static PublicUserResponse fromUser(User user) {
        return new PublicUserResponse(user.getId(), user.getDisplayUsername(), user.getFirstName(),
                user.getLastName(), user.getAvatarUrl());
    }
}
