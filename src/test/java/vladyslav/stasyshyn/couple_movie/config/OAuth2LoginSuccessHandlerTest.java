package vladyslav.stasyshyn.couple_movie.config;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.test.util.ReflectionTestUtils;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.service.OAuthCodeService;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** IMP-09 (D-08): Google sign-in success paths and the error paths that must end on the generic failure page. */
class OAuth2LoginSuccessHandlerTest {

    private static final String FRONTEND = "http://frontend.test";

    private final UserRepository users = mock(UserRepository.class);
    private final OAuthCodeService codes = mock(OAuthCodeService.class);
    private final OAuth2LoginSuccessHandler handler = new OAuth2LoginSuccessHandler(codes, users);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(handler, "frontendUrl", FRONTEND);
        when(users.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(codes.issue(any(User.class))).thenReturn("one-time-code");
    }

    @Test
    void newGoogleUserIsCreatedVerifiedAndRedirectedWithAOneTimeCode() throws Exception {
        when(users.findByEmail("new.person@example.com")).thenReturn(Optional.empty());
        when(users.findByDisplayUsername("person")).thenReturn(Optional.empty());

        MockHttpServletResponse response = signIn(google("New.Person@Example.com", true, "New", "Person"));

        assertThat(response.getRedirectedUrl()).isEqualTo(FRONTEND + "/oauth2/redirect?code=one-time-code");
        User created = savedUser();
        assertThat(created.getEmail()).isEqualTo("new.person@example.com");
        assertThat(created.getDisplayUsername()).isEqualTo("person");
        assertThat(created.getGoogleId()).isEqualTo("google-sub-1");
        assertThat(created.getRole()).isEqualTo(Role.USER);
        assertThat(created.isVerified()).isTrue();
        assertThat(created.getPassword()).isNull();
    }

    @Test
    void takenUsernameGetsASuffixInsteadOfFailing() throws Exception {
        when(users.findByEmail("someone@example.com")).thenReturn(Optional.empty());
        when(users.findByDisplayUsername("smith")).thenReturn(Optional.of(new User()));

        signIn(google("someone@example.com", true, "Ann", "Smith"));

        assertThat(savedUser().getDisplayUsername()).startsWith("smith_").hasSize("smith_".length() + 5);
    }

    @Test
    void withoutANameTheUsernameComesFromTheEmail() throws Exception {
        when(users.findByEmail("solo@example.com")).thenReturn(Optional.empty());
        when(users.findByDisplayUsername(any())).thenReturn(Optional.empty());

        signIn(google("solo@example.com", "true", null, null));

        assertThat(savedUser().getDisplayUsername()).isEqualTo("solo");
    }

    @Test
    void existingVerifiedUserKeepsThePasswordAndGetsTheGoogleIdLinked() throws Exception {
        User existing = User.builder().id(7L).email("known@example.com").password("hash").isVerified(true).build();
        when(users.findByEmail("known@example.com")).thenReturn(Optional.of(existing));

        MockHttpServletResponse response = signIn(google("known@example.com", true, "K", "Nown"));

        assertThat(response.getRedirectedUrl()).endsWith("/oauth2/redirect?code=one-time-code");
        User saved = savedUser();
        assertThat(saved.getPassword()).isEqualTo("hash");
        assertThat(saved.getGoogleId()).isEqualTo("google-sub-1");
    }

    @Test
    void missingEmailEndsOnTheFailurePage() throws Exception {
        MockHttpServletResponse response = signIn(google(null, true, "No", "Mail"));

        assertThat(response.getRedirectedUrl()).isEqualTo(FRONTEND + OAuth2LoginSuccessHandler.OAUTH_FAILED_PATH);
        verify(users, never()).save(any());
        verify(codes, never()).issue(any());
    }

    @Test
    void anUnexpectedErrorEndsOnTheFailurePageWithoutDetails() throws Exception {
        when(users.findByEmail(any())).thenThrow(new IllegalStateException("database down: secret detail"));

        MockHttpServletResponse response = signIn(google("err@example.com", true, "E", "Rr"));

        assertThat(response.getRedirectedUrl()).isEqualTo(FRONTEND + OAuth2LoginSuccessHandler.OAUTH_FAILED_PATH);
        assertThat(response.getContentAsString()).doesNotContain("secret detail");
        verify(codes, never()).issue(any());
    }

    private User savedUser() {
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(users).save(captor.capture());
        return captor.getValue();
    }

    private MockHttpServletResponse signIn(DefaultOAuth2User principal) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        handler.onAuthenticationSuccess(new MockHttpServletRequest(), response,
                new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "google"));
        return response;
    }

    private static DefaultOAuth2User google(String email, Object emailVerified, String given, String family) {
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("sub", "google-sub-1");
        attributes.put("email_verified", emailVerified);
        if (email != null) {
            attributes.put("email", email);
        }
        if (given != null) {
            attributes.put("given_name", given);
        }
        if (family != null) {
            attributes.put("family_name", family);
        }
        return new DefaultOAuth2User(List.of(new SimpleGrantedAuthority("OAUTH2_USER")), attributes, "sub");
    }
}
