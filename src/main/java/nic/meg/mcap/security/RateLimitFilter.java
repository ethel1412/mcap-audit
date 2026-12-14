
package nic.meg.mcap.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final long WINDOW_MS = 60_000L;

    private static final String RATE_LIMIT_MESSAGE =
            "Too many requests. Please wait before trying again.";

    /*
     * Limits are applied independently per IP address and endpoint.
     *
     * Password reset:
     * request-otp  : 5 requests/minute
     * verify-otp   : 10 requests/minute
     * complete     : 5 requests/minute
     *
     * Existing routes retain their 10 requests/minute limit.
     */
    private static final Map<String, Integer> ENDPOINT_LIMITS =
            Map.ofEntries(
                    Map.entry("/institute-form", 10),
                    Map.entry("/submit", 10),
                    Map.entry("/login", 10),
                    Map.entry("/register", 10),
                    Map.entry("/forgot-password", 10),
                    Map.entry("/captcha/get-captcha", 10),

                    Map.entry("/reset-password/request-otp", 5),
                    Map.entry("/reset-password/verify-otp", 10),
                    Map.entry("/reset-password/complete", 5)
            );

    /*
     * Key format:
     * client IP + endpoint
     *
     * Value:
     * [request count, window start time]
     */
    private final Map<String, long[]> requestCounters =
            new ConcurrentHashMap<>();

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain)
            throws ServletException, IOException {

        String endpoint = getApplicationPath(request);

        Integer maxRequests = ENDPOINT_LIMITS.get(endpoint);

        // Endpoint is not configured for rate limiting.
        if (maxRequests == null) {
            filterChain.doFilter(request, response);
            return;
        }

        String clientIp = getClientIp(request);

        String counterKey = clientIp + "|" + endpoint;

        long now = System.currentTimeMillis();

        /*
         * ConcurrentHashMap.compute() makes the counter update atomic
         * for a particular IP and endpoint.
         */
        long[] counter = requestCounters.compute(
                counterKey,
                (key, current) -> {

                    if (current == null
                            || now - current[1] >= WINDOW_MS) {

                        return new long[]{1, now};
                    }

                    return new long[]{
                            current[0] + 1,
                            current[1]
                    };
                });

        if (counter[0] > maxRequests) {

            response.setStatus(429);

            response.setContentType("application/json");
            response.setCharacterEncoding("UTF-8");
            response.setHeader("Cache-Control", "no-store");

            response.getWriter().write(
                    "{\"success\":false,\"message\":\""
                            + RATE_LIMIT_MESSAGE
                            + "\"}"
            );

            return;
        }

        filterChain.doFilter(request, response);
    }

    /**
     * Returns the request path without the application's context path.
     *
     * Example:
     * /mcap/reset-password/request-otp
     * becomes:
     * /reset-password/request-otp
     */
    private String getApplicationPath(HttpServletRequest request) {

        String requestUri = request.getRequestURI();
        String contextPath = request.getContextPath();

        if (contextPath != null
                && !contextPath.isEmpty()
                && requestUri.startsWith(contextPath)) {

            requestUri = requestUri.substring(contextPath.length());
        }

        return requestUri;
    }

    /**
     * Uses the servlet container's remote address.
     *
     * X-Forwarded-For is deliberately not trusted here because
     * clients can spoof it unless the reverse proxy is configured
     * to overwrite and securely control that header.
     */
    private String getClientIp(HttpServletRequest request) {

        String remoteAddress = request.getRemoteAddr();

        if (remoteAddress == null || remoteAddress.isBlank()) {
            return "UNKNOWN";
        }

        return remoteAddress;
    }
}
