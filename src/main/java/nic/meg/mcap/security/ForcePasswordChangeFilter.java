package nic.meg.mcap.security;

import java.io.IOException;
import java.util.List;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import nic.meg.mcap.entities.User;

/**
 * Forces INSTITUTE users who logged in with a temporary password
 * (User.passwordChangeRequired = true) to set a new password before using any
 * other page.
 *
 * Not a @Component on purpose: it is registered only inside the security chain
 * (see SecurityConfig), so it runs once, after authentication.
 */
public class ForcePasswordChangeFilter extends OncePerRequestFilter {

	public static final String CHANGE_URL = "/force-change-password";

	/** URLs still reachable while the password change is pending. */
	private static final List<String> ALLOWED_PREFIXES = List.of(CHANGE_URL, "/logout", "/key/get-publickey",
			"/captcha/", "/error", "/css/", "/js/", "/images/", "/webfonts/", "/pdf/", "/favicon");

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {

		if (mustChangePassword()) {
			String path = request.getRequestURI().substring(request.getContextPath().length());
			boolean allowed = ALLOWED_PREFIXES.stream().anyMatch(path::startsWith);

			if (!allowed) {
				if (isAjax(request)) {
					response.setStatus(HttpServletResponse.SC_FORBIDDEN);
					response.setContentType("application/json");
					response.getWriter().write("{\"status\":\"PASSWORD_CHANGE_REQUIRED\",\"redirectUrl\":\""
							+ request.getContextPath() + CHANGE_URL + "\"}");
				} else {
					response.sendRedirect(request.getContextPath() + CHANGE_URL);
				}
				return;
			}
		}

		chain.doFilter(request, response);
	}

	/**
	 * True only for a logged-in INSTITUTE user still holding the temporary
	 * password.
	 */
	private boolean mustChangePassword() {
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth == null || !auth.isAuthenticated() || !(auth.getPrincipal() instanceof User user)) {
			return false;
		}
		boolean isInstitute = auth.getAuthorities().stream().anyMatch(a -> "ROLE_INSTITUTE".equals(a.getAuthority()));
		return isInstitute && Boolean.TRUE.equals(user.isPasswordChangeRequired());
	}

	private boolean isAjax(HttpServletRequest request) {
		String accept = request.getHeader("Accept");
		return "XMLHttpRequest".equals(request.getHeader("X-Requested-With"))
				|| (accept != null && accept.contains("application/json"));
	}
}
