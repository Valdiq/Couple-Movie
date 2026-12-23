package vladyslav.stasyshyn.couple_movie.ratelimit;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.RateLimitExceededException;
import vladyslav.stasyshyn.couple_movie.loadtest.LoadTestUsers;

import java.io.IOException;
import java.util.List;

/**
 * Applies the per-IP and per-user limits of IMP-05 (D-07, T-05, P-09) to the abuse-prone endpoints.
 * Runs inside the security chain after the JWT filter, so the signed-in user is known.
 * Per-account limits on login and email sending live in {@code AuthenticationService}.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    /** One limited endpoint group; the first matching rule wins. {@code null} policy means none for that key. */
    record Rule(String method, String pattern, String ipPolicy, String userPolicy) {
    }

    static final List<Rule> RULES = List.of(
            new Rule("POST", "/api/v1/auth/authenticate", "login-ip", null),
            new Rule("POST", "/api/v1/auth/register", "register-ip", null),
            new Rule("POST", "/api/v1/auth/forgot-password", "email-ip", null),
            new Rule("POST", "/api/v1/auth/resend-verification", "email-ip", null),
            new Rule("POST", "/api/v1/auth/oauth2/exchange", "token-ip", null),
            new Rule("POST", "/api/v1/auth/verify-email", "token-ip", null),
            new Rule("POST", "/api/v1/auth/forgot-password-token", "token-ip", null),
            new Rule("GET", "/api/v1/me/export", null, "account-user"),
            new Rule("DELETE", "/api/v1/me", null, "account-user"),
            new Rule("POST", "/api/v1/support/feedback", "email-ip", "feedback-user"),
            new Rule("POST", "/api/v1/ai/chat/stream", "ai-ip", "ai-chat-user"),
            new Rule("GET", "/api/v1/movies/search/ai", "ai-ip", "ai-search-user"),
            new Rule("GET", "/api/v1/movies/recommendations", "ai-ip", "ai-recommend-user"),
            new Rule("GET", "/api/v1/group-watch/*/recommendations", "ai-ip", "ai-recommend-user"),
            new Rule("POST", "/api/v1/import/**", "import-ip", "import-user"),
            new Rule("POST", "/api/v1/invites", "invite-ip", "invite-create-user"),
            new Rule("POST", "/api/v1/invites/guest", "invite-join-ip", null),
            new Rule("POST", "/api/v1/invites/**", "invite-ip", null),
            new Rule("GET", "/api/v1/invites", "invite-ip", null),
            new Rule("DELETE", "/api/v1/invites/**", "invite-ip", null),
            new Rule("POST", "/api/v1/guest/session/swipes", "guest-swipe-ip", null),
            new Rule("GET", "/api/v1/guest/**", "guest-ip", null),
            new Rule("POST", "/api/v1/live-swipe/sessions", null, "live-swipe-start-user"),
            new Rule("POST", "/api/v1/live-swipe/sessions/*/swipes", null, "live-swipe-swipe-user"),
            new Rule("GET", "/api/v1/live-swipe/sessions/*/events", null, "live-swipe-stream-user"),
            new Rule("GET", "/api/v1/live-swipe/**", null, "live-swipe-user"),
            new Rule("POST", "/api/v1/live-swipe/**", null, "live-swipe-user"),
            new Rule("POST", "/api/v1/push/**", null, "push-user"),
            new Rule("PUT", "/api/v1/push/**", null, "push-user"),
            new Rule("GET", "/api/v1/taste/**", null, "taste-user"),
            new Rule("POST", "/api/v1/surprise/**", null, "surprise-user"),
            new Rule("GET", "/api/v1/sealed-ratings/**", null, "sealed-user"),
            new Rule("POST", "/api/v1/sealed-ratings/**", null, "sealed-user"),
            new Rule("POST", "/api/v1/group-votes/groups/*", null, "group-vote-start-user"),
            new Rule("GET", "/api/v1/group-votes/**", null, "group-vote-user"),
            new Rule("POST", "/api/v1/group-votes/**", null, "group-vote-user"),
            new Rule("POST", "/api/v1/movie-nights/couple", null, "movie-night-plan-user"),
            new Rule("POST", "/api/v1/movie-nights/groups/*", null, "movie-night-plan-user"),
            new Rule("PUT", "/api/v1/movie-nights/*", null, "movie-night-plan-user"),
            new Rule("GET", "/api/v1/movie-nights/**", null, "movie-night-user"),
            new Rule("POST", "/api/v1/movie-nights/**", null, "movie-night-user"),
            new Rule("GET", "/api/v1/wrapped/**", null, "wrapped-user"),
            new Rule("POST", "/api/v1/plan-interest/**", null, "plan-interest-user"),
            new Rule("PUT", "/api/v1/plan-interest/**", null, "plan-interest-user"),
            new Rule("GET", "/api/v1/skips/**", null, "skips-user"),
            new Rule("POST", "/api/v1/skips/**", null, "skips-user"),
            new Rule("PUT", "/api/v1/skips/**", null, "skips-user"),
            new Rule("DELETE", "/api/v1/skips/**", null, "skips-user"),
            new Rule("POST", "/api/v1/movies/batch-ratings", "search-ip", "search-user"),
            new Rule("GET", "/api/v1/movies/**", "search-ip", "search-user"),
            new Rule("GET", "/api/v1/emotions/**", "search-ip", "search-user"));

    private final RateLimiter rateLimiter;
    private final int forwardedHops;
    private final boolean exemptLoadTestUsers;
    private final AntPathMatcher matcher = new AntPathMatcher();

    public RateLimitFilter(RateLimiter rateLimiter, RateLimitProperties properties) {
        this(rateLimiter, properties, false);
    }

    /**
     * @param exemptLoadTestUsers IMP-17: when true ({@code app.loadtest.seed-enabled}, staging only), signed-in
     *                            synthetic load-test users skip the per-IP limits, because the whole test runs from
     *                            one runner address. Their per-user limits still apply.
     */
    public RateLimitFilter(RateLimiter rateLimiter, RateLimitProperties properties, boolean exemptLoadTestUsers) {
        this.rateLimiter = rateLimiter;
        this.forwardedHops = properties.forwardedHops();
        this.exemptLoadTestUsers = exemptLoadTestUsers;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain) throws ServletException, IOException {
        Rule rule = match(request);
        if (rule != null) {
            try {
                User user = currentUser();
                if (rule.ipPolicy() != null && !(exemptLoadTestUsers && user != null
                        && LoadTestUsers.isLoadTestEmail(user.getEmail()))) {
                    rateLimiter.consume(rule.ipPolicy(), "ip:" + clientIp(request, forwardedHops));
                }
                Long userId = user == null ? null : user.getId();
                if (rule.userPolicy() != null && userId != null) {
                    rateLimiter.consume(rule.userPolicy(), "user:" + userId);
                }
            } catch (RateLimitExceededException ex) {
                writeTooManyRequests(response, ex.getRetryAfterSeconds());
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private Rule match(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        for (Rule rule : RULES) {
            if (rule.method().equalsIgnoreCase(request.getMethod()) && matcher.match(rule.pattern(), path)) {
                return rule;
            }
        }
        return null;
    }

    private static User currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof User user ? user : null;
    }

    /**
     * The client address. {@code server.forward-headers-strategy: framework} rewrites {@code getRemoteAddr()} to the
     * left-most {@code X-Forwarded-For} entry, which the client controls, so read the original request instead:
     * with {@code hops = n > 0} take the n-th entry from the right (added by our own proxy), else the TCP peer.
     */
    static String clientIp(HttpServletRequest request, int hops) {
        ServletRequest raw = request;
        while (raw instanceof HttpServletRequestWrapper wrapper) {
            raw = wrapper.getRequest();
        }
        HttpServletRequest original = (HttpServletRequest) raw;
        if (hops > 0) {
            String forwarded = original.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                String[] parts = forwarded.split(",");
                int index = parts.length - hops;
                if (index >= 0) {
                    return parts[index].trim();
                }
            }
        }
        return original.getRemoteAddr();
    }

    static void writeTooManyRequests(HttpServletResponse response, long retryAfterSeconds) throws IOException {
        String message = RateLimitExceededException.MESSAGE;
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(retryAfterSeconds));
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"Too Many Requests\",\"status\":429,"
                + "\"detail\":\"" + message + "\",\"message\":\"" + message + "\",\"code\":\"RATE_LIMITED\"}");
    }
}
