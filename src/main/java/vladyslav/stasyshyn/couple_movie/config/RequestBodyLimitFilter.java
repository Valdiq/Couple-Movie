package vladyslav.stasyshyn.couple_movie.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;

/**
 * Rejects request bodies above {@code app.max-request-body} (IMP-05, D-07): a declared larger
 * {@code Content-Length} gets 413 before anything is read; a chunked body stops being read at the limit,
 * which the JSON reader reports as 400.
 */
public class RequestBodyLimitFilter extends OncePerRequestFilter {

    static final String DETAIL = "The request is too large.";

    private final long defaultMaxBytes;
    private final Map<String, Long> pathLimits;

    public RequestBodyLimitFilter(long maxBytes) {
        this(maxBytes, Map.of());
    }

    /** @param pathLimits exact request paths (without context path) with their own, larger limit (F-04 upload) */
    public RequestBodyLimitFilter(long maxBytes, Map<String, Long> pathLimits) {
        this.defaultMaxBytes = maxBytes;
        this.pathLimits = Map.copyOf(pathLimits);
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain) throws ServletException, IOException {
        long maxBytes = pathLimits.getOrDefault(
                request.getRequestURI().substring(request.getContextPath().length()), defaultMaxBytes);
        if (request.getContentLengthLong() > maxBytes) {
            response.setStatus(HttpStatus.PAYLOAD_TOO_LARGE.value());
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.setCharacterEncoding("UTF-8");
            response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"Payload Too Large\",\"status\":413,"
                    + "\"detail\":\"" + DETAIL + "\",\"message\":\"" + DETAIL + "\",\"code\":\"PAYLOAD_TOO_LARGE\"}");
            return;
        }
        chain.doFilter(request.getContentLengthLong() < 0 ? new Limited(request, maxBytes) : request, response);
    }

    /** Body of unknown length: fail once more than {@code maxBytes} have been read. */
    private static final class Limited extends HttpServletRequestWrapper {
        private final long maxBytes;
        private ServletInputStream stream;

        Limited(HttpServletRequest request, long maxBytes) {
            super(request);
            this.maxBytes = maxBytes;
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (stream == null) {
                ServletInputStream in = super.getInputStream();
                stream = new ServletInputStream() {
                    private long count;

                    @Override
                    public int read() throws IOException {
                        int b = in.read();
                        if (b >= 0) {
                            check(1);
                        }
                        return b;
                    }

                    @Override
                    public int read(@NonNull byte[] buf, int off, int len) throws IOException {
                        int n = in.read(buf, off, len);
                        if (n > 0) {
                            check(n);
                        }
                        return n;
                    }

                    private void check(int n) throws IOException {
                        count += n;
                        if (count > maxBytes) {
                            throw new IOException("Request body exceeds " + maxBytes + " bytes");
                        }
                    }

                    @Override
                    public boolean isFinished() {
                        return in.isFinished();
                    }

                    @Override
                    public boolean isReady() {
                        return in.isReady();
                    }

                    @Override
                    public void setReadListener(ReadListener listener) {
                        in.setReadListener(listener);
                    }
                };
            }
            return stream;
        }
    }
}
