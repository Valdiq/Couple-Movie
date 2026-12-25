package vladyslav.stasyshyn.couple_movie.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.config.JwtService;
import vladyslav.stasyshyn.couple_movie.entity.AuthToken;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.repository.AuthTokenRepository;
import vladyslav.stasyshyn.couple_movie.safety.AccountBlockedException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;

/**
 * One-time codes for the Google sign-in redirect (IMP-04, D-16). The redirect URL carries only this code;
 * the browser swaps it for a JWT with a POST. Codes are random, stored hashed, single use and valid 60 s.
 */
@Service
@RequiredArgsConstructor
public class OAuthCodeService {

    static final long CODE_TTL_SECONDS = 60;
    public static final String INVALID_CODE_MESSAGE =
            "This sign-in link is invalid or has expired. Please sign in again.";

    private static final SecureRandom RANDOM = new SecureRandom();

    private final AuthTokenRepository authTokenRepository;
    private final JwtService jwtService;

    @Transactional
    public String issue(User user) {
        authTokenRepository.deleteExpired(AuthToken.TokenType.OAUTH_CODE, LocalDateTime.now());
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String code = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        authTokenRepository.save(AuthToken.builder()
                .token(hash(code))
                .user(user)
                .type(AuthToken.TokenType.OAUTH_CODE)
                .expiresAt(LocalDateTime.now().plusSeconds(CODE_TTL_SECONDS))
                .build());
        return code;
    }

    @Transactional
    public String exchange(String code) {
        if (code == null || code.isBlank() || code.length() > 100) {
            throw new BadRequestException("INVALID_CODE", INVALID_CODE_MESSAGE);
        }
        AuthToken token = authTokenRepository.findByToken(hash(code))
                .filter(t -> t.getType() == AuthToken.TokenType.OAUTH_CODE)
                .orElseThrow(() -> new BadRequestException("INVALID_CODE", INVALID_CODE_MESSAGE));
        // Delete first: only the request that removes the row may use the code.
        if (authTokenRepository.deleteByIdReturningCount(token.getId()) != 1
                || token.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw new BadRequestException("INVALID_CODE", INVALID_CODE_MESSAGE);
        }
        // Blocked between the redirect and this call.
        if (token.getUser().isBlocked()) {
            throw new AccountBlockedException(token.getUser());
        }
        return jwtService.generateToken(token.getUser());
    }

    static String hash(String code) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
