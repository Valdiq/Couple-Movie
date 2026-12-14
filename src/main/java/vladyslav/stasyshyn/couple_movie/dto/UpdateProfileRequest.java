package vladyslav.stasyshyn.couple_movie.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import vladyslav.stasyshyn.couple_movie.validation.ValidAvatarUrl;

/** Fields a user may change on their own profile; unknown fields are ignored (IMP-03, D-22). */
public record UpdateProfileRequest(
        @JsonProperty("avatar_url")
        @ValidAvatarUrl
        String avatarUrl) {
}
