package vladyslav.stasyshyn.couple_movie.exception;

import com.stripe.exception.StripeException;
import jakarta.validation.ConstraintViolationException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.NonNull;
import org.springframework.lang.Nullable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.RestClientException;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.interest.UsageEvents;
import vladyslav.stasyshyn.couple_movie.safety.SafetyLog;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Turns every error into an RFC 7807 problem (IMP-03, findings D-06, T-08).
 * Only messages written for users ({@link ApiException}, bean validation) reach the client;
 * everything else gets a generic text and is logged server-side.
 * Each problem also carries a {@code message} property equal to {@code detail}, which the frontend reads.
 */
@Slf4j
@RequiredArgsConstructor
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    static final String GENERIC_500 = "Something went wrong on our side. Please try again later.";
    static final String UPSTREAM_503 = "A service we depend on is unavailable. Please try again later.";

    private final UsageEvents events;

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ProblemDetail> handleApi(ApiException ex) {
        // Counted here because the caller's transaction (and its lock on the user's row) has ended by now.
        if (ex instanceof SubscriptionLimitExceededException reached && reached.getLimit() != null
                && SecurityContextHolder.getContext().getAuthentication() instanceof Authentication auth
                && auth.getPrincipal() instanceof User user) {
            events.limit(user, reached.getLimit());
        }
        ProblemDetail problem = problem(ex.getStatus(), ex.getMessage());
        if (ex.getCode() != null) {
            problem.setProperty("code", ex.getCode());
        }
        ex.getProperties().forEach(problem::setProperty);
        if (ex instanceof RateLimitExceededException limited) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header(HttpHeaders.RETRY_AFTER, Long.toString(limited.getRetryAfterSeconds()))
                    .body(problem);
        }
        return respond(problem);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ProblemDetail> handleConstraintViolation(ConstraintViolationException ex) {
        String detail = ex.getConstraintViolations().stream()
                .map(v -> v.getMessage()).findFirst().orElse("Validation failed");
        return respond(coded(problem(HttpStatus.BAD_REQUEST, detail), "VALIDATION_FAILED"));
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ProblemDetail> handleBadCredentials(BadCredentialsException ex) {
        SafetyLog.loginFailed();
        return respond(coded(problem(HttpStatus.UNAUTHORIZED, "Invalid email or password"), "INVALID_CREDENTIALS"));
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ProblemDetail> handleAuthentication(AuthenticationException ex) {
        return respond(coded(problem(HttpStatus.UNAUTHORIZED, "Authentication failed"), "AUTH_FAILED"));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleAccessDenied(AccessDeniedException ex) {
        return respond(coded(problem(HttpStatus.FORBIDDEN, "You do not have access to this resource"), "ACCESS_DENIED"));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetail> handleDataIntegrity(DataIntegrityViolationException ex) {
        log.warn("Data integrity violation: {}", ex.getMostSpecificCause().getMessage());
        return respond(coded(problem(HttpStatus.CONFLICT,
                "The request conflicts with existing data or breaks a data rule"), "DATA_CONFLICT"));
    }

    @ExceptionHandler({RestClientException.class, StripeException.class})
    public ResponseEntity<ProblemDetail> handleUpstream(Exception ex) {
        log.error("Upstream service failure", ex);
        return respond(coded(problem(HttpStatus.SERVICE_UNAVAILABLE, UPSTREAM_503), "UPSTREAM_UNAVAILABLE"));
    }

    /** Thrown by libraries for bad input; their messages are not written for users. */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> handleIllegalArgument(IllegalArgumentException ex) {
        log.warn("Rejected request: {}", ex.getMessage());
        return respond(coded(problem(HttpStatus.BAD_REQUEST, "Invalid request"), "INVALID_REQUEST"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception ex) {
        log.error("Unhandled error", ex);
        return respond(coded(problem(HttpStatus.INTERNAL_SERVER_ERROR, GENERIC_500), "INTERNAL_ERROR"));
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(@NonNull MethodArgumentNotValidException ex,
                                                                  @NonNull HttpHeaders headers,
                                                                  @NonNull HttpStatusCode status,
                                                                  @NonNull WebRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError fe : ex.getBindingResult().getFieldErrors()) {
            errors.putIfAbsent(fe.getField(), fe.getDefaultMessage());
        }
        String detail = ex.getBindingResult().getAllErrors().stream()
                .map(e -> e.getDefaultMessage()).findFirst().orElse("Validation failed");
        ProblemDetail problem = coded(problem(HttpStatus.BAD_REQUEST, detail), "VALIDATION_FAILED");
        problem.setProperty("errors", errors);
        return ResponseEntity.badRequest().headers(headers).body(problem);
    }

    /** Spring MVC's own exceptions (malformed JSON, wrong types, 404, 405 ...): keep Spring's generic text. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(@NonNull Exception ex, @Nullable Object body,
                                                             @NonNull HttpHeaders headers,
                                                             @NonNull HttpStatusCode statusCode,
                                                             @NonNull WebRequest request) {
        ResponseEntity<Object> response = super.handleExceptionInternal(ex, body, headers, statusCode, request);
        if (response != null && response.getBody() instanceof ProblemDetail problem) {
            problem.setProperty("message", problem.getDetail());
            problem.setProperty("code", statusCode(statusCode));
        }
        return response;
    }

    /** Every problem gets a code: the status's generic one here, replaced by a specific one where there is one. */
    private static ProblemDetail problem(HttpStatusCode status, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("message", detail);
        problem.setProperty("code", statusCode(status));
        return problem;
    }

    private static ProblemDetail coded(ProblemDetail problem, String code) {
        problem.setProperty("code", code);
        return problem;
    }

    /** P5.2: the generic, stable code of a status. The frontend translates codes, not English details. */
    static String statusCode(HttpStatusCode status) {
        return switch (status.value()) {
            case 400 -> "BAD_REQUEST";
            case 401 -> "UNAUTHORIZED";
            case 403 -> "FORBIDDEN";
            case 404 -> "NOT_FOUND";
            case 405 -> "METHOD_NOT_ALLOWED";
            case 409 -> "CONFLICT";
            case 413 -> "PAYLOAD_TOO_LARGE";
            case 415 -> "UNSUPPORTED_MEDIA_TYPE";
            case 429 -> "RATE_LIMITED";
            case 503 -> "SERVICE_UNAVAILABLE";
            default -> status.is5xxServerError() ? "INTERNAL_ERROR" : "BAD_REQUEST";
        };
    }

    private static ResponseEntity<ProblemDetail> respond(ProblemDetail problem) {
        return ResponseEntity.status(problem.getStatus()).body(problem);
    }
}
