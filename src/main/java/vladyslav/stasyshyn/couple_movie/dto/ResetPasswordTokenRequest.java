package vladyslav.stasyshyn.couple_movie.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import vladyslav.stasyshyn.couple_movie.validation.InputBounds;

public record ResetPasswordTokenRequest(
        @NotBlank(message = "Token is required")
        @Size(max = InputBounds.MAX_TOKEN, message = "Invalid token")
        String token,
        @NotBlank(message = "Password is required")
        @Size(min = 8, max = InputBounds.MAX_NEW_PASSWORD, message = "Password must be 8 to 72 characters long")
        String newPassword) {
}
