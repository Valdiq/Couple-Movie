package vladyslav.stasyshyn.couple_movie.config;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.util.EmailNormalizer;
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.safety.AccountBlockedException;
import vladyslav.stasyshyn.couple_movie.safety.SafetyLog;
import vladyslav.stasyshyn.couple_movie.service.OAuthCodeService;

import java.io.IOException;
import java.util.Locale;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class OAuth2LoginSuccessHandler extends SimpleUrlAuthenticationSuccessHandler {

    /** Frontend route the browser lands on when Google sign-in fails; the login page shows a generic message. */
    public static final String OAUTH_FAILED_PATH = "/login?error=oauth_failed";

    private final OAuthCodeService oAuthCodeService;
    private final UserRepository userRepository;

    @Value("${app.frontend.url}")
    private String frontendUrl;

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException, ServletException {
        try {
            OAuth2User oAuth2User = (OAuth2User) authentication.getPrincipal();
            String email = EmailNormalizer.normalize(oAuth2User.getAttribute("email"));
            // IMP-04 (D-05): only a Google-verified email may create or link an account.
            if (email == null || !isTrue(oAuth2User.getAttribute("email_verified"))) {
                getRedirectStrategy().sendRedirect(request, response, frontendUrl + OAUTH_FAILED_PATH);
                return;
            }
            User user = userRepository.findByEmail(email)
                    .map(existing -> link(existing, oAuth2User.getAttribute("sub")))
                    .orElseGet(() -> create(email, oAuth2User));

            if (user.isBlocked()) {
                SafetyLog.loginBlocked(user.getId());
                UriComponentsBuilder blocked = UriComponentsBuilder.fromUriString(frontendUrl + "/login")
                        .queryParam("error", AccountBlockedException.code(user).toLowerCase(Locale.ROOT));
                new AccountBlockedException(user).getProperties().forEach(blocked::queryParam);
                getRedirectStrategy().sendRedirect(request, response, blocked.build().toUriString());
                return;
            }

            // IMP-04 (D-16): no JWT in the URL; the frontend swaps this one-time code for a token via POST.
            String targetUrl = UriComponentsBuilder.fromUriString(frontendUrl + "/oauth2/redirect")
                    .queryParam("code", oAuthCodeService.issue(user))
                    .build().toUriString();

            getRedirectStrategy().sendRedirect(request, response, targetUrl);
        } catch (Exception e) {
            // IMP-03 (D-06, T-07): details stay in the server log; the browser gets a generic error code.
            log.error("OAuth2 login success handling failed", e);
            getRedirectStrategy().sendRedirect(request, response, frontendUrl + OAUTH_FAILED_PATH);
        }
    }

    /**
     * Google proved the owner controls this email. If the account was never verified, its password may
     * have been set by someone who registered the address first (pre-account takeover), so drop it and
     * revoke its tokens; the owner can set a new password with "Forgot password".
     */
    private User link(User user, String googleId) {
        if (!user.isVerified()) {
            user.setPassword(null);
            user.setVerified(true);
            user.revokeTokens();
        }
        if (user.getGoogleId() == null) {
            user.setGoogleId(googleId);
        }
        return userRepository.save(user);
    }

    private User create(String email, OAuth2User oAuth2User) {
        String firstName = oAuth2User.getAttribute("given_name");
        String lastName = oAuth2User.getAttribute("family_name");
        String defaultUsername = (lastName != null && !lastName.isEmpty()) ? lastName.toLowerCase()
                : (firstName != null && !firstName.isEmpty()) ? firstName.toLowerCase()
                  : email.split("@")[0];
        String finalUsername = defaultUsername;
        if (userRepository.findByDisplayUsername(defaultUsername).isPresent()) {
            finalUsername = defaultUsername + "_" + UUID.randomUUID().toString().substring(0, 5);
        }
        User created = userRepository.save(User.builder()
                .email(email)
                .firstName(firstName)
                .lastName(lastName)
                .displayUsername(finalUsername)
                .googleId(oAuth2User.getAttribute("sub"))
                .role(Role.USER)
                .avatarUrl(oAuth2User.getAttribute("picture"))
                .isVerified(true)
                .build());
        SafetyLog.newAccount(created.getId(), "google");
        return created;
    }

    private static boolean isTrue(Object value) {
        return Boolean.TRUE.equals(value) || "true".equalsIgnoreCase(String.valueOf(value));
    }
}
