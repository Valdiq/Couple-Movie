package vladyslav.stasyshyn.couple_movie.config;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;
import vladyslav.stasyshyn.couple_movie.entity.User;

import java.nio.charset.StandardCharsets;
import javax.crypto.SecretKey;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

@Service
public class JwtService {

    static final String TOKEN_VERSION_CLAIM = "ver";

    /** IMP-13: the account id, so a token of a deleted account never fits a new account with the same email. */
    static final String USER_ID_CLAIM = "uid";

    @Value("${app.jwt.secret}")
    private String secretKey;

    @Value("${app.jwt.expiration-ms}")
    private long jwtExpiration;

    /** SHA-256 of the published tutorial key that used to be the in-code fallback (D-02). */
    private static final String PUBLISHED_FALLBACK_KEY_SHA256 =
            "3354cfcf65c7b2e6840ea6f880aede239750cb1d063950c4e8fd9fbf9ec73a32";
    private static final int MIN_KEY_BYTES = 32;

    @PostConstruct
    void validateSecret() {
        if (secretKey == null || secretKey.isBlank()) {
            throw new IllegalStateException("JWT_SECRET is not set");
        }
        if (PUBLISHED_FALLBACK_KEY_SHA256.equals(sha256(secretKey.trim().toUpperCase(Locale.ROOT)))) {
            throw new IllegalStateException("JWT_SECRET is the publicly known fallback key; set a new random secret");
        }
        byte[] keyBytes;
        try {
            keyBytes = Decoders.BASE64.decode(secretKey);
        } catch (RuntimeException e) {
            throw new IllegalStateException("JWT_SECRET must be base64", e);
        }
        if (keyBytes.length < MIN_KEY_BYTES) {
            throw new IllegalStateException("JWT_SECRET must decode to at least " + MIN_KEY_BYTES + " bytes");
        }
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public String extractUsername(String token) {
        return extractClaim(token, Claims::getSubject);
    }

    public <T> T extractClaim(String token, Function<Claims, T> claimsResolver) {
        final Claims claims = extractAllClaims(token);
        return claimsResolver.apply(claims);
    }

    public String generateToken(UserDetails userDetails) {
        return generateToken(new HashMap<>(), userDetails);
    }

    public String generateToken(Map<String, Object> extraClaims, UserDetails userDetails) {
        Map<String, Object> claims = new HashMap<>(extraClaims);
        if (userDetails instanceof User user) {
            claims.put(TOKEN_VERSION_CLAIM, user.getTokenVersion());
            if (user.getId() != null) claims.put(USER_ID_CLAIM, user.getId());
        }
        return Jwts.builder()
                .claims(claims)
                .subject(userDetails.getUsername())
                .issuedAt(new Date(System.currentTimeMillis()))
                .expiration(new Date(System.currentTimeMillis() + jwtExpiration))
                .signWith(getSignInKey(), Jwts.SIG.HS256)
                .compact();
    }

    /**
     * Valid when signed by us, not expired, for this user, and (IMP-04) issued at the user's current
     * token version to a verified account that is not paused or banned. Tokens without a version (issued before IMP-04) are rejected.
     */
    public boolean isTokenValid(String token, UserDetails userDetails) {
        final String username = extractUsername(token);
        if (!username.equals(userDetails.getUsername()) || isTokenExpired(token)) {
            return false;
        }
        if (userDetails instanceof User user) {
            Integer version = extractClaim(token, c -> c.get(TOKEN_VERSION_CLAIM, Integer.class));
            // Tokens issued before IMP-13 carry no id; they expire on their own.
            Long uid = extractClaim(token, c -> c.get(USER_ID_CLAIM, Long.class));
            return user.isVerified() && !user.isBlocked() && version != null && version == user.getTokenVersion()
                    && (uid == null || uid.equals(user.getId()));
        }
        return true;
    }

    private boolean isTokenExpired(String token) {
        return extractExpiration(token).before(new Date());
    }

    private Date extractExpiration(String token) {
        return extractClaim(token, Claims::getExpiration);
    }

    private Claims extractAllClaims(String token) {
        return Jwts.parser()
                .verifyWith(getSignInKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    private SecretKey getSignInKey() {
        byte[] keyBytes = Decoders.BASE64.decode(secretKey);
        return Keys.hmacShaKeyFor(keyBytes);
    }
}
