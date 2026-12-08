package nic.meg.mcap.security;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.header.writers.XXssProtectionHeaderWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.thymeleaf.extras.springsecurity6.dialect.SpringSecurityDialect;

import jakarta.servlet.http.HttpServletResponse;
import nic.meg.mcap.config.CustomAuthenticationProvider;
import nic.meg.mcap.config.CustomAuthenticationSuccessHandler;
import nic.meg.mcap.config.NoCacheFilter;
import nic.meg.mcap.exception.OtpRequiredException;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private static final Logger logger = LoggerFactory.getLogger(SecurityConfig.class);
    private final CustomAuthenticationProvider customAuthProvider;
    private final CustomAuthenticationSuccessHandler customAuthenticationSuccessHandler;
    private final RateLimitFilter rateLimitFilter;
    private final AuthenticationConfiguration authenticationConfiguration;
    private final NoCacheFilter noCacheFilter;

    public SecurityConfig(@Lazy CustomAuthenticationProvider customAuthProvider,
                          CustomAuthenticationSuccessHandler customAuthenticationSuccessHandler, RateLimitFilter rateLimitFilter,
                          AuthenticationConfiguration authenticationConfiguration, NoCacheFilter noCacheFilter) {

        this.customAuthProvider = customAuthProvider;
        this.customAuthenticationSuccessHandler = customAuthenticationSuccessHandler;
        this.rateLimitFilter = rateLimitFilter;
        this.authenticationConfiguration = authenticationConfiguration;
        this.noCacheFilter = noCacheFilter;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    SecurityContextRepository httpSessionSecurityContextRepository() {
        HttpSessionSecurityContextRepository repository = new HttpSessionSecurityContextRepository();

        return repository;
    }

    @Bean
    CaptchaValidationFilter captchaValidationFilter() {
        return new CaptchaValidationFilter();
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {

        CustomAuthenticationFilter customFilter = new CustomAuthenticationFilter();

        customFilter.setAuthenticationManager(getAuthenticationManager());
        customFilter.setFilterProcessesUrl("/login/process");
        customFilter.setAuthenticationSuccessHandler(customAuthenticationSuccessHandler);

        customFilter.setAuthenticationFailureHandler((request, response, exception) -> {

            response.setContentType("application/json");
            response.setCharacterEncoding("UTF-8");

            // ================= OTP REQUIRED =================

            if (exception instanceof OtpRequiredException) {

                response.setStatus(HttpServletResponse.SC_OK);

                response.getWriter().write("""
							{
							  "status":"OTP_REQUIRED",
							  "message":"OTP sent successfully"
							}
						""");

                return;
            }

            // ================= LOGIN FAILED =================

            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);

            response.getWriter().write("""
						{
						  "status":"LOGIN_FAILED",
						  "message":"Invalid credentials"
						}
					""");
        });

        // "/captcha/get-captcha" is exempt from CSRF: it only generates a new CAPTCHA
        // image and changes no user data, so the CAPTCHA loads on every page.
        // The payment webhook is server-to-server (no browser session or CSRF token);
        // its handler MUST verify Cashfree's x-webhook-signature and timestamp.
        http.csrf(csrf -> csrf.ignoringRequestMatchers("/applicants/payment/webhook", "/otp/**",
                        "/captcha/get-captcha"))
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .addFilterBefore(noCacheFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(rateLimitFilter, UsernamePasswordAuthenticationFilter.class)

                .addFilterBefore(captchaValidationFilter(), UsernamePasswordAuthenticationFilter.class)

                .addFilterAt(customFilter, UsernamePasswordAuthenticationFilter.class)

                // Institutes with a temporary password must set a new one before using any page
                .addFilterAfter(new ForcePasswordChangeFilter(), AuthorizationFilter.class)

                .authenticationProvider(customAuthProvider)

                .securityContext(securityContext -> securityContext
                        .securityContextRepository(httpSessionSecurityContextRepository()))

                .authorizeHttpRequests(auth -> auth.requestMatchers(HttpMethod.TRACE, "/**").denyAll()
                        // PUBLIC (no login). Keep this list to pre-login pages and static assets only.
                        // Spring Security uses the FIRST matching rule, so anything listed here wins over
                        // every role rule below it. Never add a broad prefix such as "/api/**" or
                        // "/user-management/**" here.
                        .requestMatchers("/", "/master/**", "/institute-form", "/submit",
                                "/districts", "/blocks", "/login", "/register",
                                "/applicant-registration", "/error", "/error/**", "/static/**", "/resources/**",
                                "/.*\\.png", "/.*\\.svg", "/.*\\.css", "/.*\\.js", "/.*\\.min.js", "/.*\\.ico",
                                "/webfonts/**", "/css/**", "/js/**", "/assets/**", "/images/**", "/webjars/**",
                                // duplicate-check calls made by the public institute registration form
                                "/api/validate/**",
                                "/institute/status", "/change-password-form",
                                "/admission-guidelines", "/contact-us", "/about", "/notifications",
                                "/participating-institutes", "/create-order", "/reset-password",
                                "/applicants/payment/payment-status", "/about", "/faq",
                                "/spot-admission-announcements", "/notices/**")
                        .permitAll()

                        // Applicant pre-login pages. Everything else under "/applicants/**" requires
                        // the APPLICANT role (see the rules further down).
                        .requestMatchers(HttpMethod.GET, "/applicants/login", "/applicants/register")
                        .permitAll()
                        // register submits the form; select-admission stores the chosen window in the
                        // session from the public home page and redirects to registration
                        .requestMatchers(HttpMethod.POST, "/applicants/register", "/applicants/select-admission")
                        .permitAll()
                        // browser is redirected back here by the payment gateway
                        .requestMatchers(HttpMethod.GET, "/applicants/payment/payment-callback")
                        .permitAll()

                        .requestMatchers(HttpMethod.POST, "/applicants/payment/webhook").permitAll()

                        .requestMatchers(HttpMethod.POST, "/captcha/get-captcha", "/key/get-publickey").permitAll()

                        // Lets captcha-restore.js refill a form after a wrong CAPTCHA
                        .requestMatchers(HttpMethod.GET, "/captcha/form-data").permitAll()

                        // First-login password change page (institutes only)
                        .requestMatchers("/force-change-password").hasRole("INSTITUTE")

                        // ---------------- User management ----------------
                        // Self-service: any logged-in user may open their own profile pages. The data call
                        // behind them (get-user-by-usercode) additionally verifies in the controller that
                        // a non-admin only reads their OWN record.
                        .requestMatchers(HttpMethod.GET, "/user-management/profile-dashboard",
                                "/user-management/user-profile", "/user-management/change-password")
                        .authenticated()
                        .requestMatchers(HttpMethod.POST, "/user-management/data/get-user-by-usercode")
                        .authenticated()
                        // Everything else (create / list / update / lock users, login activities,
                        // update-profile) is administration.
                        .requestMatchers("/user-management/**").hasRole("ADMIN")

                        // ---------------- JSON APIs under /api ----------------
                        .requestMatchers("/api/admin/**").hasAnyRole("ADMIN", "CONTROLLER")
                        .requestMatchers("/api/applicants/**").hasRole("APPLICANT")
                        .requestMatchers(HttpMethod.GET, "/api/combinations/for-applicant/**").authenticated()
                        .requestMatchers("/api/combinations/**").hasRole("INSTITUTE")
                        .requestMatchers("/api/data/eligibility/**").hasAnyRole("ADMIN", "CONTROLLER")
                        // schedule notification badge in the shared layout (not user specific)
                        .requestMatchers("/api/notifications/**").authenticated()
                        // "/api/institute/**" and "/api/admission-window/**" are INSTITUTE, see below
                        .requestMatchers("/stream-data/**").hasAnyRole("ADMIN", "INSTITUTE", "APPLICANT")

                        // ---------------- Applicant area ----------------
                        // Institutes review applicants' uploaded documents. The controller also checks that
                        // the caller is the owner or an institute.
                        .requestMatchers(HttpMethod.GET, "/applicants/documents/*")
                        .hasAnyRole("APPLICANT", "INSTITUTE")
                        // Pre-login applicant pages are public (rules near the top); the rest is applicant-only.
                        .requestMatchers("/applicants/**").hasRole("APPLICANT")

                        .requestMatchers("/controller/admissions/**", "/roadmap",
                                "/schedule-data/**", "/mis/**",
                                // Programme / department approvals: Admin and Controller
                                "/controller/approvals/**", "/programme-requests/admin/**",
                                "/department-requests/controller/**")
                        .hasAnyRole("ADMIN", "CONTROLLER")

                        // Step templates: Controllers may only READ them (the schedule create/list/view
                        // pages load them). Create/update/delete/auto-generate fall through to the
                        // ADMIN-only "/step-template-data/**" rule below.
                        .requestMatchers(HttpMethod.GET, "/step-template-data/templates/**")
                        .hasAnyRole("ADMIN", "CONTROLLER")

                        .requestMatchers(HttpMethod.POST, "/otp/**").permitAll()

                        .requestMatchers("/profile/**").authenticated()

                        .requestMatchers(HttpMethod.POST, "/role-data/**")
                        .hasRole("ADMIN")

                        .requestMatchers("/programme-requests/**", "/department-requests/**", "/admission-window/**",
                                "/institute/**")
                        .hasAnyRole("INSTITUTE", "CONTROLLER")

                        .requestMatchers("/admin/dashboard", "/admin/institute-seat-summary",
                                "/admin/institute-seat-summary/**", "/step-template-data/**",
                                // Master Roadmap editor page (Admin only)
                                "/schedule-management/step-templates")
                        .hasRole("ADMIN")

                        .requestMatchers("/institute-dashboard", "/institute-registration-fee/**",
                                "/seat-reservations/page/**", "/seat-reservations/**", "/api/admission-window/**",
                                "/manage-programmes-data/**", "/institute-pages/**", "/institute/programmes/**",
                                "/api/institute/**", "/institute/**", "/programme-data/**",
                                "/institute-departments/**", "/programmes-offered/**", "/institute/status",
                                "/institute/correction/**", "/institute/view-applications",
                                "/institute-notifications/**", "/institute/profile", "/institute/profile/update",
                                "/institute/seat-fee/**")
                        .hasRole("INSTITUTE")

                        .requestMatchers("/control-panel/**", "/admission-criteria/page/**",
                                "/admission-criteria/data/**", "/merit-list/**", "/controller/**",
                                "/controller/seat-approvals/**", "/eligibility/data/**", "/seat-allotment/page/**",
                                "/seat-allotment-data/**", "/mis/**")
                        .hasRole("CONTROLLER")

                        .requestMatchers("/role-data/**").authenticated()

                        .requestMatchers("/applicant/**").hasRole("APPLICANT")

                        // Schedule pages (create / list / view). The step-templates page is ADMIN-only
                        // and is matched by the earlier ADMIN rule. The data APIs behind these pages
                        // ("/schedule-data/**") were already limited to these two roles.
                        .requestMatchers("/schedule-management/**").hasAnyRole("ADMIN", "CONTROLLER")

                        .requestMatchers("/menu", "/dashboard", "/admin/**", "/secure/**",
                                "/role-management/**", "institute-departments/**",
                                "/programmes-offered/**", "/semesters/data/**", "/subject-assignments/data/**",
                                "/programme-subjects/**", "/subject-data/**", "/seat-matrix/**", "/admission-window/**",
                                "/admission-criterion/data/**", "/programmes-offered/data/**",
                                "/seat-reservations/page/**", "/seat-reservations/**", "/grievances/**")
                        .authenticated()

                        .anyRequest().denyAll())

                .exceptionHandling(ex -> ex.authenticationEntryPoint((request, response, authException) -> {

                    String uri = request.getRequestURI();

                    if (uri.equals("/change-password-form") || isProtectedPath(uri)) {

                        response.sendRedirect(request.getContextPath() + "/login");

                    } else {
                        response.sendError(HttpServletResponse.SC_NOT_FOUND);
                    }
                }))

                .formLogin(form -> form.loginPage("/login").loginProcessingUrl("/login/process").permitAll()

                        .failureHandler((request, response, authException) -> {

                            String referer = request.getHeader("Referer");

                            if (referer != null && referer.contains("/institute-login")) {

                                response.sendRedirect(request.getContextPath() + "/institute-login?error");

                            } else if (referer != null && referer.contains("/applicants/login")) {

                                response.sendRedirect(request.getContextPath() + "/applicants/login?error");

                            } else {

                                response.sendRedirect(request.getContextPath() + "/login?error");
                            }
                        })

                        .successHandler(customAuthenticationSuccessHandler))

                .logout(logout -> logout.logoutUrl("/logout").invalidateHttpSession(true).clearAuthentication(true)
                        .deleteCookies("JSESSIONID").logoutSuccessUrl("/"))

                .sessionManagement(sess -> sess.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                        .invalidSessionUrl("/").sessionFixation(session -> session.changeSessionId()).maximumSessions(1)
                        .expiredUrl("/login?expired"))

                .headers(headers -> headers.addHeaderWriter((request, response) -> {
                            headers.cacheControl(Customizer.withDefaults());

                            response.setHeader("Cross-Origin-Opener-Policy", "same-origin");

                            response.setHeader("Cross-Origin-Embedder-Policy", "credentialless");

                            response.setHeader("Cross-Origin-Resource-Policy", "same-origin");
                        })

                        .referrerPolicy(referrer -> referrer
                                .policy(ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))

                        .xssProtection(
                                xss -> xss.headerValue(XXssProtectionHeaderWriter.HeaderValue.ENABLED_MODE_BLOCK))

                        .httpStrictTransportSecurity(
                                hsts -> hsts.includeSubDomains(true).preload(true).maxAgeInSeconds(31536000))

                        .frameOptions(frame -> frame.sameOrigin())

                        .cacheControl(Customizer.withDefaults())

                        .contentTypeOptions(Customizer.withDefaults())

                        // Cashfree is the only payment gateway; no other payment hosts are allowed.
                        .contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'self'; " +

                                        // Cashfree checkout SDK
                                        "script-src 'self' " +
                                        "https://sdk.cashfree.com " +
                                        "https://cdn.ux4g.gov.in " +
                                        "https://cdn.jsdelivr.net; " +

                                        // 'unsafe-inline' allowed for styles only (templates still use style="").
                                        // script-src stays strict, so injected scripts are still blocked.
                                        "style-src 'self' 'unsafe-inline' " +
                                        "https://cdn.ux4g.gov.in " +
                                        "https://fonts.googleapis.com " +
                                        "https://cdn.jsdelivr.net " +
                                        "https://cdnjs.cloudflare.com; " +

                                        "font-src 'self' data: " +
                                        "https://fonts.gstatic.com " +
                                        "https://cdn.ux4g.gov.in " +
                                        "https://cdnjs.cloudflare.com " +
                                        "https://cdn.jsdelivr.net; " +

                                        // Cashfree JS makes XHR calls to its APIs
                                        "connect-src 'self' " +
                                        "https://api.cashfree.com " +
                                        "https://sandbox.cashfree.com; " +

                                        // Cashfree checkout may render inside an iframe
                                        "frame-src 'self' " +
                                        "https://sdk.cashfree.com " +
                                        "https://payments.cashfree.com " +
                                        "https://payments-test.cashfree.com; " +

                                        "img-src 'self' data: https:; " +

                                        // Cashfree's SDK redirects by POSTing a form to
                                        // <host>/pg/view/sessions/checkout; Chrome also enforces
                                        // form-action on the redirects that follow, so the hosted
                                        // payment page origins must be listed too.
                                        "form-action 'self' " +
                                        "https://sandbox.cashfree.com " +
                                        "https://payments-test.cashfree.com " +
                                        "https://api.cashfree.com " +
                                        "https://payments.cashfree.com; " +
                                        "object-src 'none'; " +
                                        "base-uri 'self'; " +
                                        "frame-ancestors 'self';"))
                        .referrerPolicy(ref -> ref.policy(ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN)));

        return http.build();
    }

    @Bean
    SpringSecurityDialect securityDialect() {
        return new SpringSecurityDialect();
    }

    private boolean isProtectedPath(String uri) {

        List<String> protectedPaths = List.of("/admin/dashboard", "/admin", "/secure", "/home", "/institute-dashboard");

        return protectedPaths.stream().anyMatch(uri::startsWith);
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource() {

        return request -> {

            CorsConfiguration config = new CorsConfiguration();

            config.setAllowedOrigins(List.of("https://megdemo1.nic.in", "http://localhost", "http://10.179.2.80",
                    "https://mcap.nic.in"));

            config.setAllowedMethods(List.of("POST", "GET", "PUT", "DELETE", "OPTIONS"));

            config.setAllowedHeaders(
                    List.of("Authorization", "Content-Type", "X-Requested-With", "Accept", "X-XSRF-TOKEN"));

            config.setAllowCredentials(true);

            return config;
        };
    }

    private AuthenticationManager getAuthenticationManager() {

        try {
            return authenticationConfiguration.getAuthenticationManager();

        } catch (Exception e) {

            throw new IllegalStateException("Failed to obtain AuthenticationManager", e);
        }
    }
}