package vladyslav.stasyshyn.couple_movie.service;

import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.config.JwtService;
import vladyslav.stasyshyn.couple_movie.dto.*;
import vladyslav.stasyshyn.couple_movie.entity.AuthToken;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.exception.ConflictException;
import vladyslav.stasyshyn.couple_movie.exception.EmailNotVerifiedException;
import vladyslav.stasyshyn.couple_movie.exception.UnauthorizedException;
import vladyslav.stasyshyn.couple_movie.util.EmailNormalizer;
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.ratelimit.RateLimiter;
import vladyslav.stasyshyn.couple_movie.safety.AccountBlockedException;
import vladyslav.stasyshyn.couple_movie.safety.SafetyLog;
import vladyslav.stasyshyn.couple_movie.validation.InputBounds;
import vladyslav.stasyshyn.couple_movie.repository.AuthTokenRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthenticationService {
    private final UserRepository repository;
    private final AuthTokenRepository authTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AuthenticationManager authenticationManager;
    private final EmailService emailService;
    private final RateLimiter rateLimiter;

    /**
     * Registers a user. The caller always gets the same answer whether or not the email is known
     * (IMP-03, D-10); if it is, the owner gets an email instead of a second account.
     * Usernames are public (invites use them), so a taken username is still reported as 409.
     */
    @Transactional
    public void register(RegisterRequest request) {
        String email = EmailNormalizer.normalize(request.email());
        if (repository.findByDisplayUsername(request.username()).isPresent()) {
            throw new ConflictException("USERNAME_TAKEN", "Username is already taken");
        }
        if (repository.findByEmail(email).isPresent()) {
            emailService.sendAccountExistsEmail(email);
            return;
        }

        var user = User.builder()
                .firstName(request.firstName())
                .lastName(request.lastName())
                .displayUsername(request.username())
                .email(email)
                .password(passwordEncoder.encode(request.password()))
                .role(Role.USER)
                .isVerified(false)
                .build();
        repository.save(Objects.requireNonNull(user));
        SafetyLog.newAccount(user.getId(), "password");

        String verifyToken = UUID.randomUUID().toString();
        AuthToken authToken = AuthToken.builder()
                .token(verifyToken)
                .user(user)
                .type(AuthToken.TokenType.VERIFY_EMAIL)
                .expiresAt(LocalDateTime.now().plusHours(48))
                .build();
        authTokenRepository.save(Objects.requireNonNull(authToken));

        emailService.sendVerificationEmail(user.getEmail(), verifyToken);
    }

    @Transactional(readOnly = true)
    public String authenticate(AuthenticationRequest request) {
        String email = EmailNormalizer.normalize(request.email());
        // IMP-05 (T-05): per-account limit, on top of the per-IP one, against distributed guessing.
        rateLimiter.consume("login-account", email);
        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(
                        email,
                        request.password()));
        var user = repository.findByEmail(email)
                .or(() -> repository.findByEmail(request.email()))
                .orElseThrow(() -> new UnauthorizedException(
                        "Invalid email or password"));
        // Checked after the password, so only the owner learns the account is unverified (IMP-04, D-05).
        if (!user.isVerified()) {
            throw new EmailNotVerifiedException();
        }
        if (user.isBlocked()) {
            SafetyLog.loginBlocked(user.getId());
            throw new AccountBlockedException(user);
        }
        return jwtService.generateToken(user);
    }

    @Transactional
    public void verifyEmail(Map<String, String> request) {
        String token = request.get("token");
        if (token == null || token.isBlank()) {
            throw new BadRequestException("Token is required");
        }
        if (token.length() > InputBounds.MAX_TOKEN) {
            throw new BadRequestException("INVALID_TOKEN", "Invalid token");
        }

        AuthToken authToken = authTokenRepository.findByToken(token)
                .orElseThrow(() -> new BadRequestException("INVALID_TOKEN", "Invalid token"));

        if (authToken.getType() != AuthToken.TokenType.VERIFY_EMAIL) {
            throw new BadRequestException("INVALID_TOKEN", "Invalid token type");
        }

        if (authToken.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw new BadRequestException("TOKEN_EXPIRED", "Token expired");
        }

        User user = authToken.getUser();
        user.setVerified(true);
        repository.save(user);

        authTokenRepository.delete(authToken);
    }

    @Transactional
    public void resendVerification(Map<String, String> request) {
        String email = request.get("email");
        if (email == null || email.isBlank()) {
            throw new BadRequestException("Email is required");
        }
        InputBounds.maxLength(email, "Email", InputBounds.MAX_EMAIL);
        // IMP-05 (D-07): at most a few emails per address, whoever asks.
        rateLimiter.consume("email-account", EmailNormalizer.normalize(email));

        // Same answer for unknown, verified and unverified emails (IMP-03, D-10).
        User user = repository.findByEmail(EmailNormalizer.normalize(email)).orElse(null);
        if (user == null || user.isVerified()) {
            return;
        }

        String verifyToken = UUID.randomUUID().toString();
        AuthToken authToken = AuthToken.builder()
                .token(verifyToken)
                .user(user)
                .type(AuthToken.TokenType.VERIFY_EMAIL)
                .expiresAt(LocalDateTime.now().plusHours(48))
                .build();
        authTokenRepository.save(Objects.requireNonNull(authToken));

        emailService.sendVerificationEmail(user.getEmail(), verifyToken);
    }

    @Transactional
    public void forgotPassword(Map<String, String> request) {
        String email = request.get("email");
        if (email == null || email.isBlank()) {
            throw new BadRequestException("Email is required");
        }
        InputBounds.maxLength(email, "Email", InputBounds.MAX_EMAIL);
        // IMP-05 (D-07): at most a few emails per address, whoever asks.
        rateLimiter.consume("email-account", EmailNormalizer.normalize(email));

        // Same answer whether or not the email is registered (IMP-03, D-10, T-12).
        User user = repository.findByEmail(EmailNormalizer.normalize(email)).orElse(null);
        if (user == null) {
            return;
        }

        String resetToken = UUID.randomUUID().toString();
        AuthToken authToken = AuthToken.builder()
                .token(resetToken)
                .user(user)
                .type(AuthToken.TokenType.RESET_PASSWORD)
                .expiresAt(LocalDateTime.now().plusHours(1))
                .build();
        authTokenRepository.save(Objects.requireNonNull(authToken));

        emailService.sendPasswordResetEmail(user.getEmail(), resetToken);
    }

    @Transactional
    public void forgotPasswordToken(ResetPasswordTokenRequest request) {
        String token = request.token();
        String newPassword = request.newPassword();

        AuthToken authToken = authTokenRepository.findByToken(token)
                .orElseThrow(() -> new BadRequestException("INVALID_TOKEN", "Invalid token"));

        if (authToken.getType() != AuthToken.TokenType.RESET_PASSWORD) {
            throw new BadRequestException("INVALID_TOKEN", "Invalid token type");
        }

        if (authToken.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw new BadRequestException("TOKEN_EXPIRED", "Token expired");
        }

        User user = authToken.getUser();
        user.setPassword(passwordEncoder.encode(newPassword));
        // The reset link reached the inbox, which proves the email; old sessions end (IMP-04, D-16).
        user.setVerified(true);
        user.revokeTokens();
        repository.save(user);

        authTokenRepository.delete(authToken);
    }

    @Transactional
    public UserProfileResponse updateProfile(User user, UpdateProfileRequest request) {
        if (request.avatarUrl() != null) {
            user.setAvatarUrl(request.avatarUrl().isEmpty() ? null : request.avatarUrl());
        }
        repository.save(Objects.requireNonNull(user));
        return UserProfileResponse.fromUser(user);
    }

    /** Revokes every token of the user (IMP-04, T-09). Anonymous callers are a no-op. */
    @Transactional
    public void logout(User user) {
        if (user == null) {
            return;
        }
        User current = repository.findById(user.getId()).orElse(null);
        if (current != null) {
            current.revokeTokens();
            repository.save(current);
        }
    }

    /** Changes the password, revokes all other sessions and returns a fresh token for this one (IMP-04). */
    @Transactional
    public String updatePassword(User user, UpdatePasswordRequest request) {
        if (request.currentPassword() == null || request.newPassword() == null
                || request.newPassword().isBlank()) {
            throw new BadRequestException("Current password and new password are required");
        }

        if (user.getPassword() == null) {
            throw new BadRequestException("Cannot reset password for Google-only accounts");
        }

        if (!passwordEncoder.matches(request.currentPassword(), user.getPassword())) {
            throw new BadRequestException("Current password is incorrect");
        }

        user.setPassword(passwordEncoder.encode(request.newPassword()));
        user.revokeTokens();
        return jwtService.generateToken(repository.save(user));
    }
}
