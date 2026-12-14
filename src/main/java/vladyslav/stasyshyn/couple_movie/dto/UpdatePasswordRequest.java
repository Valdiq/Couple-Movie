package vladyslav.stasyshyn.couple_movie.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import vladyslav.stasyshyn.couple_movie.validation.InputBounds;

public record UpdatePasswordRequest(
        @NotBlank(message = "Current password is required")
        @Size(max = InputBounds.MAX_PASSWORD, message = "Current password is too long")
        String currentPassword,
        @NotBlank(message = "New password is required")
        @Size(min = 8, max = InputBounds.MAX_NEW_PASSWORD, message = "New password must be 8 to 72 characters long")
        String newPassword) {
}
