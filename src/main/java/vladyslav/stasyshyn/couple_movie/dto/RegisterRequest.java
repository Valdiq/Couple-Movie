package vladyslav.stasyshyn.couple_movie.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import vladyslav.stasyshyn.couple_movie.validation.InputBounds;
import vladyslav.stasyshyn.couple_movie.validation.ValidName;
import vladyslav.stasyshyn.couple_movie.validation.ValidUsername;

@Builder
public record RegisterRequest(
        @NotBlank(message = "First name is required")
        @Size(max = InputBounds.MAX_NAME, message = "First name must be at most 50 characters")
        @ValidName(message = "First name can only contain letters, spaces, hyphens and apostrophes")
        String firstName,
        @NotBlank(message = "Last name is required")
        @Size(max = InputBounds.MAX_NAME, message = "Last name must be at most 50 characters")
        @ValidName(message = "Last name can only contain letters, spaces, hyphens and apostrophes")
        String lastName,
        @NotBlank(message = "Username is required")
        @Size(max = InputBounds.MAX_USERNAME, message = "Username must be at most 30 characters")
        @ValidUsername
        String username,
        @NotBlank(message = "Email is required")
        @Size(max = InputBounds.MAX_EMAIL, message = "Email is too long")
        @Email(message = "Email must be valid")
        String email,
        @NotBlank(message = "Password is required")
        @Size(min = 8, max = InputBounds.MAX_NEW_PASSWORD, message = "Password must be 8 to 72 characters long")
        String password) {
}
