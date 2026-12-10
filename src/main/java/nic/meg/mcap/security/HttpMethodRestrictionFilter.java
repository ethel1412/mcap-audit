
package nic.meg.mcap.security;

import java.io.IOException;
import java.util.Set;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class HttpMethodRestrictionFilter extends OncePerRequestFilter {

    private static final Set<String> ALLOWED_METHODS = Set.of(
            "GET",
            "POST",
            "HEAD",
            "PUT",
            "DELETE",
            "OPTIONS"
    );

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        String method = request.getMethod().toUpperCase();

        if (!ALLOWED_METHODS.contains(method)) {
            response.setHeader("Allow",
                    "GET, POST, HEAD, PUT, DELETE, OPTIONS");
            response.sendError(
                    HttpServletResponse.SC_METHOD_NOT_ALLOWED,
                    "HTTP method not allowed"
            );
            return;
        }

        filterChain.doFilter(request, response);
    }
}
