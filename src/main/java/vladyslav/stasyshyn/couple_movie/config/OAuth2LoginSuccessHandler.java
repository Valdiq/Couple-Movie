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

import java.io.IOException;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class OAuth2LoginSuccessHandler extends SimpleUrlAuthenticationSuccessHandler {

    /** Frontend route the browser lands on when Google sign-in fails; the login page shows a generic message. */
    public static final String OAUTH_FAILED_PATH = "/login?error=oauth_failed";

    private final JwtService jwtService;
    private final UserRepository userRepository;

    @Value("${app.frontend.url}")
    private String frontendUrl;

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException, ServletException {
        try {
            OAuth2User oAuth2User = (OAuth2User) authentication.getPrincipal();
            String email = EmailNormalizer.normalize(oAuth2User.getAttribute("email"));
            if (email == null) {
                getRedirectStrategy().sendRedirect(request, response, frontendUrl + OAUTH_FAILED_PATH);
                return;
            }
            String googleId = oAuth2User.getAttribute("sub");
        String firstName = oAuth2User.getAttribute("given_name");
        String lastName = oAuth2User.getAttribute("family_name");
        String picture = oAuth2User.getAttribute("picture");

        String defaultUsername = (lastName != null && !lastName.isEmpty()) ? lastName.toLowerCase()
                : (firstName != null && !firstName.isEmpty()) ? firstName.toLowerCase()
                  : (email != null ? email.split("@")[0] : "user");

        Optional<User> userOptional = userRepository.findByEmail(email);
        User user;
        if (userOptional.isPresent()) {
            user = userOptional.get();
            if (user.getGoogleId() == null) {
                user.setGoogleId(googleId);
                userRepository.save(user);
            }
        } else {
            // Ensure username uniqueness
            String finalUsername = defaultUsername;
            if (userRepository.findByDisplayUsername(defaultUsername).isPresent()) {
                finalUsername = defaultUsername + "_" + UUID.randomUUID().toString().substring(0, 5);
            }

            user = User.builder()
                    .email(email)
                    .firstName(firstName)
                    .lastName(lastName)
                    .displayUsername(finalUsername)
                    .googleId(googleId)
                    .role(Role.USER)
                    .avatarUrl(picture)
                    .build();
            userRepository.save(user);
        }

            String token = jwtService.generateToken(user);
            String targetUrl = UriComponentsBuilder.fromUriString(frontendUrl + "/oauth2/redirect")
                    .queryParam("token", token)
                    .build().toUriString();

            getRedirectStrategy().sendRedirect(request, response, targetUrl);
        } catch (Exception e) {
            // IMP-03 (D-06, T-07): details stay in the server log; the browser gets a generic error code.
            log.error("OAuth2 login success handling failed", e);
            getRedirectStrategy().sendRedirect(request, response, frontendUrl + OAUTH_FAILED_PATH);
        }
    }
}
