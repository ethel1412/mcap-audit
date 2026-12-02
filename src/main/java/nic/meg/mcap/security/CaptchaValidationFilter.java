package nic.meg.mcap.security;

import java.io.IOException;
import java.net.URI;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

@Component
public class CaptchaValidationFilter extends OncePerRequestFilter {

	private static final String SESSION_CAPTCHA_KEY = "captchaText";
	private static final String CAPTCHA_PARAM = "captcha";

	/** Session key holding the user's submitted values after a wrong CAPTCHA. */
	private static final String SESSION_FORM_DATA_KEY = "CAPTCHA_FAILED_FORM_DATA";

	/** GET endpoint (served by this filter) that returns saved values once. */
	private static final String FORM_DATA_URI = "/captcha/form-data";

	private static final ObjectMapper MAPPER = new ObjectMapper();

	// ADDED: "/institute/status" and "/force-change-password" (both pages now have
	// a CAPTCHA)
	private static final List<String> PROTECTED_URIS = Arrays.asList("/submit", "/login", "/login/process",
			"/applicants/register", "/forgot-password", "/institute/status", "/force-change-password");

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
			throws ServletException, IOException {

		String method = request.getMethod();
		String uri = request.getRequestURI();

		// ================= RESTORE ENDPOINT =================
		if ("GET".equalsIgnoreCase(method) && uri.endsWith(FORM_DATA_URI)) {
			HttpSession session = request.getSession(false);
			Object data = (session != null) ? session.getAttribute(SESSION_FORM_DATA_KEY) : null;
			if (session != null) {
				session.removeAttribute(SESSION_FORM_DATA_KEY); // one-time read
			}
			response.setContentType("application/json");
			response.setHeader("Cache-Control", "no-store");
			response.getWriter().write(data != null ? MAPPER.writeValueAsString(data) : "{}");
			return;
		}

		boolean isProtected = "POST".equalsIgnoreCase(method) && PROTECTED_URIS.stream().anyMatch(uri::endsWith);

		if (isProtected) {
			HttpSession session = request.getSession(false);
			String sessionCaptcha = (session != null) ? (String) session.getAttribute(SESSION_CAPTCHA_KEY) : null;
			String userCaptcha = request.getParameter(CAPTCHA_PARAM);

			if (sessionCaptcha == null || userCaptcha == null || !sessionCaptcha.equalsIgnoreCase(userCaptcha.trim())) {

				// ================= REGISTER (AJAX) =================
				if (uri.endsWith("/applicants/register")) {
					writeJson(response, """
							{
							    "errorCode":"INVALID_CAPTCHA",
							    "message":"Invalid captcha"
							}
							""");
				}

				// ================= LOGIN (AJAX) =================
				else if (uri.endsWith("/login/process")) {
					writeJson(response, """
							{
							    "status":"INVALID_CAPTCHA",
							    "message":"Invalid captcha"
							}
							""");
				}

				// ================= NORMAL FORM PAGES =================
				// Saves what the user typed, then redirects back; captcha-restore.js refills
				// the form.
				else {
					saveFormData(request);
					response.sendRedirect(buildRedirect(request, uri));
				}

				return;
			}

			if (session != null) {
				session.removeAttribute(SESSION_CAPTCHA_KEY);
			}
		}

		filterChain.doFilter(request, response);
	}

	/**
	 * Saves submitted values (minus passwords, CAPTCHA and CSRF token) so the page
	 * can refill them.
	 */
	private void saveFormData(HttpServletRequest request) {
		Map<String, String[]> saved = new LinkedHashMap<>();
		request.getParameterMap().forEach((name, values) -> {
			String n = name.toLowerCase();
			if (n.contains("password") || n.contains("captcha") || n.startsWith("_csrf")) {
				return;
			}
			saved.put(name, values);
		});
		request.getSession(true).setAttribute(SESSION_FORM_DATA_KEY, saved);
	}

	/**
	 * Goes back to the page the form came from (same site only), else the old
	 * default.
	 */
	private String buildRedirect(HttpServletRequest request, String uri) {
		String ctx = request.getContextPath();
		String referer = request.getHeader("Referer");
		if (referer != null) {
			try {
				URI ref = URI.create(referer);
				if (ref.getHost() == null || ref.getHost().equalsIgnoreCase(request.getServerName())) {
					String path = ref.getRawPath();
					if (path != null && path.startsWith(ctx) && !path.contains("//")) {
						return path + "?error=captcha";
					}
				}
			} catch (IllegalArgumentException ignored) {
				// fall through to default
			}
		}
		String fallback = uri.endsWith("/submit") ? "/institute-form" : uri.substring(ctx.length());
		return ctx + fallback + "?error=captcha";
	}

	private void writeJson(HttpServletResponse response, String json) throws IOException {
		response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
		response.setContentType("application/json");
		response.getWriter().write(json);
	}
}
