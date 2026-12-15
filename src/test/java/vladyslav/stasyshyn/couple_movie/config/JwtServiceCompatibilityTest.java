package vladyslav.stasyshyn.couple_movie.config;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** IMP-06 (S-04): the jjwt 0.13 upgrade keeps HS256 tokens and still rejects unsigned ones. */
class JwtServiceCompatibilityTest {

    // Fake key, encoded at runtime so no key-like literal sits in the source.
    private static final String SECRET = Base64.getEncoder()
            .encodeToString("test-only-jwt-signing-key-not-a-real-secret!".getBytes(StandardCharsets.UTF_8));
    private static final UserDetails ALICE = new User("alice@example.com", "x", List.of());

    private static JwtService service() {
        JwtService service = new JwtService();
        ReflectionTestUtils.setField(service, "secretKey", SECRET);
        ReflectionTestUtils.setField(service, "jwtExpiration", 60_000L);
        return service;
    }

    @Test
    void issuesHs256TokensThatRoundTrip() {
        JwtService jwt = service();
        String token = jwt.generateToken(ALICE);
        String header = new String(Base64.getUrlDecoder().decode(token.split("\\.")[0]), StandardCharsets.UTF_8);
        assertThat(header).contains("\"alg\":\"HS256\"");
        assertThat(jwt.extractUsername(token)).isEqualTo("alice@example.com");
        assertThat(jwt.isTokenValid(token, ALICE)).isTrue();
    }

    @Test
    void acceptsHs256TokenSignedWithTheSameKeyByAnotherIssuerBuild() {
        String token = Jwts.builder().subject("alice@example.com")
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(SECRET)), Jwts.SIG.HS256)
                .compact();
        assertThat(service().extractUsername(token)).isEqualTo("alice@example.com");
    }

    @Test
    void rejectsUnsignedToken() {
        String unsigned = Jwts.builder().subject("alice@example.com")
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .compact();
        assertThatThrownBy(() -> service().extractUsername(unsigned)).isInstanceOf(RuntimeException.class);
    }
}
