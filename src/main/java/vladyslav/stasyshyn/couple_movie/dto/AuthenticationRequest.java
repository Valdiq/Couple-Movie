package vladyslav.stasyshyn.couple_movie.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import vladyslav.stasyshyn.couple_movie.validation.InputBounds;

@Builder
public record AuthenticationRequest(
        @NotBlank(message = "Email is required")
        @Size(max = InputBounds.MAX_EMAIL, message = "Email is too long")
        String email,
        @NotBlank(message = "Password is required")
        @Size(max = InputBounds.MAX_PASSWORD, message = "Password is too long")
        String password) {
}
