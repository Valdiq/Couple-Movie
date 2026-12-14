package vladyslav.stasyshyn.couple_movie.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import vladyslav.stasyshyn.couple_movie.dto.*;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.UnauthorizedException;
import vladyslav.stasyshyn.couple_movie.service.AuthenticationService;
import vladyslav.stasyshyn.couple_movie.service.OAuthCodeService;

import java.util.Map;

/**
 * Controller for user authentication and specific registration.
 */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthenticationController {

    static final String REGISTER_MESSAGE =
            "Thanks! We have sent a confirmation email. Check your inbox to finish setting up your account.";
    static final String RESEND_MESSAGE =
            "If this email belongs to an account that still needs verification, we have sent a new link.";
    static final String FORGOT_MESSAGE =
            "If this email belongs to an account, we have sent a link to reset the password.";

    private final AuthenticationService service;
    private final OAuthCodeService oAuthCodeService;

    @Value("${app.frontend.url}")
    private String frontendUrl;

    /**
     * Register a new user in the system.
     *
     * @param request  The registration request payload containing user details.
     * @param response The HTTP servlet response.
     * @return A neutral message: the same whether or not the email already had an account (IMP-03, D-10).
     *         The client signs in with {@code /authenticate} afterwards.
     */
    @PostMapping("/register")
    public ResponseEntity<Map<String, String>> register(@Valid @RequestBody RegisterRequest request, HttpServletResponse response) {
        service.register(request);
        return ResponseEntity.ok(Map.of("message", REGISTER_MESSAGE));
    }

    /**
     * Authenticate an existing user and generate a JWT token.
     *
     * @param request  The authentication request payload containing credentials.
     * @param response The HTTP servlet response.
     * @return A map containing the success message and generated JWT token.
     */
    @PostMapping("/authenticate")
    public ResponseEntity<Map<String, String>> authenticate(@Valid @RequestBody AuthenticationRequest request, HttpServletResponse response) {
        String token = service.authenticate(request);
        return ResponseEntity.ok(Map.of("message", "Authenticated successfully", "token", token));
    }

    /**
     * Swap the one-time code from the Google sign-in redirect for a JWT (IMP-04, D-16). Each code works once.
     *
     * @param request The map containing {@code code}.
     * @return A map containing the JWT.
     */
    @PostMapping("/oauth2/exchange")
    public ResponseEntity<Map<String, String>> exchangeOAuthCode(@RequestBody Map<String, String> request) {
        return ResponseEntity.ok(Map.of("token", oAuthCodeService.exchange(request.get("code"))));
    }

    /**
     * Log out the currently authenticated user by clearing the security context.
     *
     * @param request  The HTTP servlet request.
     * @param response The HTTP servlet response.
     * @return A map containing the success message.
     */
    @PostMapping("/logout")
    public ResponseEntity<Map<String, String>> logout(@AuthenticationPrincipal User user,
                                                      HttpServletRequest request, HttpServletResponse response) {
        // IMP-04 (T-09): bump the token version so this (and every other) token of the user stops working.
        service.logout(user);
        SecurityContextHolder.clearContext();
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        return ResponseEntity.ok(Map.of("message", "Logged out successfully"));
    }


    /**
     * Get the currently authenticated user's profile.
     *
     * @param user The currently authenticated user.
     * @return The user profile response.
     */
    @GetMapping("/me")
    public ResponseEntity<UserProfileResponse> getCurrentUser(@AuthenticationPrincipal User user) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return ResponseEntity.ok(UserProfileResponse.fromUser(user));
    }

    /**
     * Update the currently authenticated user's profile.
     *
     * @param user    The currently authenticated user.
     * @param request The map containing the updated profile fields.
     * @return The updated user profile response.
     */
    @PutMapping("/me")
    public ResponseEntity<UserProfileResponse> updateProfile(@AuthenticationPrincipal User user, @Valid @RequestBody UpdateProfileRequest request) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return ResponseEntity.ok(service.updateProfile(user, request));
    }

    /**
     * Update the authenticated user's password. Requires current password verification.
     *
     * @param user    The currently authenticated user.
     * @param request The update password request payload.
     * @return A map containing the success message.
     */
    @PostMapping("/update-password")
    public ResponseEntity<Map<String, Object>> updatePassword(@AuthenticationPrincipal User user, @Valid @RequestBody UpdatePasswordRequest request) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        String token = service.updatePassword(user, request);
        // Other sessions are signed out; this one continues with the new token.
        return ResponseEntity.ok(Map.of("message", "Password updated successfully", "token", token));
    }

    /**
     * Verify a user's email address using a verification token.
     *
     * @param request The map containing the verification token.
     * @return A map containing the success message.
     */
    @PostMapping("/verify-email")
    public ResponseEntity<Map<String, Object>> verifyEmail(@RequestBody Map<String, String> request) {
        service.verifyEmail(request);
        return ResponseEntity.ok(Map.of("message", "Email verified successfully"));
    }

    /**
     * Resend the email verification link to a user.
     *
     * @param request The map containing the user's email address.
     * @return A map containing the success message.
     */
    @PostMapping("/resend-verification")
    public ResponseEntity<Map<String, Object>> resendVerification(@RequestBody Map<String, String> request) {
        service.resendVerification(request);
        return ResponseEntity.ok(Map.of("message", RESEND_MESSAGE));
    }

    /**
     * Initiate the forgot password flow by sending a reset link to the user's email.
     *
     * @param request The map containing the user's email address.
     * @return A map containing the success message.
     */
    @PostMapping("/forgot-password")
    public ResponseEntity<Map<String, Object>> forgotPassword(@RequestBody Map<String, String> request) {
        service.forgotPassword(request);
        return ResponseEntity.ok(Map.of("message", FORGOT_MESSAGE));
    }

    /**
     * Reset a user's password using a valid reset token.
     *
     * @param request The reset password token request payload.
     * @return A map containing the success message.
     */
    @PostMapping("/forgot-password-token")
    public ResponseEntity<Map<String, Object>> forgotPasswordToken(@Valid @RequestBody ResetPasswordTokenRequest request) {
        service.forgotPasswordToken(request);
        return ResponseEntity.ok(Map.of("message", "Password reset successfully"));
    }
}
