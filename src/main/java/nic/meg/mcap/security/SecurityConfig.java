
package nic.meg.mcap.security;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.ServletContextInitializer;
import org.springframework.boot.web.servlet.server.CookieSameSiteSupplier;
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
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.ConcurrentSessionControlAuthenticationStrategy;
import org.springframework.security.web.authentication.session.RegisterSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.header.writers.XXssProtectionHeaderWriter;
import org.springframework.security.web.session.HttpSessionEventPublisher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.thymeleaf.extras.springsecurity6.dialect.SpringSecurityDialect;

import jakarta.servlet.SessionCookieConfig;
import jakarta.servlet.http.HttpServletResponse;
import nic.meg.mcap.config.CustomAuthenticationProvider;
import nic.meg.mcap.config.CustomAuthenticationSuccessHandler;
import nic.meg.mcap.config.NoCacheFilter;
import nic.meg.mcap.exception.OtpRequiredException;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private static final Logger logger =
            LoggerFactory.getLogger(SecurityConfig.class);

    private final CustomAuthenticationProvider customAuthProvider;
    private final CustomAuthenticationSuccessHandler customAuthenticationSuccessHandler;
    private final RateLimitFilter rateLimitFilter;
    private final AuthenticationConfiguration authenticationConfiguration;
    private final NoCacheFilter noCacheFilter;

    public SecurityConfig(
            @Lazy CustomAuthenticationProvider customAuthProvider,
            CustomAuthenticationSuccessHandler customAuthenticationSuccessHandler,
            RateLimitFilter rateLimitFilter,
            AuthenticationConfiguration authenticationConfiguration,
            NoCacheFilter noCacheFilter) {

        this.customAuthProvider = customAuthProvider;
        this.customAuthenticationSuccessHandler =
                customAuthenticationSuccessHandler;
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
        return new HttpSessionSecurityContextRepository();
    }

    /*
     * Finding #8:
     * Configure the JSESSIONID cookie with SameSite=Strict.
     */
    @Bean
    CookieSameSiteSupplier sessionCookieSameSiteSupplier() {
        return CookieSameSiteSupplier.ofStrict()
                .whenHasName("JSESSIONID");
    }

    /*
     * Finding #8:
     * Configure session cookie security attributes.
     *
     * Secure is controlled through:
     * MCAP_SESSION_COOKIE_SECURE=true (production HTTPS)
     *
     * Keep it false for local HTTP development.
     */
    @Bean
    ServletContextInitializer sessionCookieConfigInitializer(
            @Value("${mcap.session-cookie.secure:false}") boolean secure) {

        return servletContext -> {
            SessionCookieConfig cookieConfig =
                    servletContext.getSessionCookieConfig();

            cookieConfig.setHttpOnly(true);
            cookieConfig.setSecure(secure);
            cookieConfig.setPath("/");
        };
    }

    /*
     * Finding #11:
     * Track sessions by username rather than User object identity.
     * This ensures separately loaded User entities are treated as
     * the same account.
     */
    @Bean
    SessionRegistry sessionRegistry() {
        return new UsernameSessionRegistry();
    }

    /*
     * Finding #11:
     * Allow a new login and expire the previous session.
     *
     * Strategy order:
     * 1. Check and expire an existing session for this username.
     * 2. Register the newly authenticated session.
     */
    @Bean
    SessionAuthenticationStrategy sessionAuthenticationStrategy(
            SessionRegistry sessionRegistry) {

        ConcurrentSessionControlAuthenticationStrategy concurrentStrategy =
                new ConcurrentSessionControlAuthenticationStrategy(
                        sessionRegistry);

        concurrentStrategy.setMaximumSessions(1);
        concurrentStrategy.setExceptionIfMaximumExceeded(false);

        return new CompositeSessionAuthenticationStrategy(List.of(
                concurrentStrategy,
                new RegisterSessionAuthenticationStrategy(sessionRegistry)
        ));
    }

    /*
     * Finding #11:
     * Notify Spring Security when an HTTP session is destroyed.
     */
    @Bean
    HttpSessionEventPublisher httpSessionEventPublisher() {
        return new HttpSessionEventPublisher();
    }

    @Bean
    CaptchaValidationFilter captchaValidationFilter() {
        return new CaptchaValidationFilter();
    }

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            SessionAuthenticationStrategy sessionAuthenticationStrategy)
            throws Exception {

        CustomAuthenticationFilter customFilter =
                new CustomAuthenticationFilter();

        customFilter.setAuthenticationManager(getAuthenticationManager());
        customFilter.setFilterProcessesUrl("/login/process");

        /*
         * Finding #11:
         * Apply the shared concurrent-session strategy to the custom
         * username/password authentication filter.
         */
        customFilter.setSessionAuthenticationStrategy(
                sessionAuthenticationStrategy);

        customFilter.setAuthenticationSuccessHandler(
                customAuthenticationSuccessHandler);

        customFilter.setAuthenticationFailureHandler(
                (request, response, exception) -> {

                    response.setContentType("application/json");
                    response.setCharacterEncoding("UTF-8");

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

                    response.setStatus(
                            HttpServletResponse.SC_UNAUTHORIZED);

                    response.getWriter().write("""
                            {
                              "status":"LOGIN_FAILED",
                              "message":"Invalid credentials"
                            }
                            """);
                });

        http.csrf(csrf -> csrf.ignoringRequestMatchers(
                        "/applicants/payment/webhook",
                        "/otp/**",
                        "/captcha/get-captcha"))

                .cors(cors -> cors.configurationSource(
                        corsConfigurationSource()))

                .addFilterBefore(
                        noCacheFilter,
                        UsernamePasswordAuthenticationFilter.class)

                .addFilterBefore(
                        rateLimitFilter,
                        UsernamePasswordAuthenticationFilter.class)

                .addFilterBefore(
                        captchaValidationFilter(),
                        UsernamePasswordAuthenticationFilter.class)

                .addFilterAt(
                        customFilter,
                        UsernamePasswordAuthenticationFilter.class)

                .addFilterAfter(
                        new ForcePasswordChangeFilter(),
                        AuthorizationFilter.class)

                .authenticationProvider(customAuthProvider)

                .securityContext(securityContext -> securityContext
                        .securityContextRepository(
                                httpSessionSecurityContextRepository()))

                .authorizeHttpRequests(auth -> auth

                        .requestMatchers(HttpMethod.TRACE, "/**")
                        .denyAll()

                        .requestMatchers(
                                "/",
                                "/master/**",
                                "/institute-form",
                                "/submit",
                                "/districts",
                                "/blocks",
                                "/login",
                                "/register",
                                "/applicant-registration",
                                "/error",
                                "/error/**",
                                "/static/**",
                                "/resources/**",
                                "/.*\\.png",
                                "/.*\\.svg",
                                "/.*\\.css",
                                "/.*\\.js",
                                "/.*\\.min.js",
                                "/.*\\.ico",
                                "/webfonts/**",
                                "/css/**",
                                "/js/**",
                                "/assets/**",
                                "/images/**",
                                "/webjars/**",
                                "/api/validate/**",
                                "/institute/status",
                                "/change-password-form",
                                "/admission-guidelines",
                                "/contact-us",
                                "/about",
                                "/notifications",
                                "/participating-institutes",
                                "/create-order",
                                "/reset-password",
                                "/applicants/payment/payment-status",
                                "/faq",
                                "/spot-admission-announcements",
                                "/notices/**")
                        .permitAll()

                        .requestMatchers(
                                HttpMethod.GET,
                                "/applicants/login",
                                "/applicants/register")
                        .permitAll()

                        .requestMatchers(
                                HttpMethod.POST,
                                "/applicants/register",
                                "/applicants/select-admission")
                        .permitAll()

                        .requestMatchers(
                                HttpMethod.GET,
                                "/applicants/payment/payment-callback")
                        .permitAll()

                        .requestMatchers(
                                HttpMethod.POST,
                                "/applicants/payment/webhook")
                        .permitAll()

                        .requestMatchers(
                                HttpMethod.POST,
                                "/captcha/get-captcha",
                                "/key/get-publickey")
                        .permitAll()

                        .requestMatchers(
                                HttpMethod.GET,
                                "/captcha/form-data")
                        .permitAll()

                        .requestMatchers(
                                HttpMethod.POST,
                                "/reset-password/request-otp",
                                "/reset-password/verify-otp",
                                "/reset-password/complete")
                        .permitAll()
                        .requestMatchers("/force-change-password")
                        .hasRole("INSTITUTE")

                        .requestMatchers(
                                HttpMethod.GET,
                                "/user-management/profile-dashboard",
                                "/user-management/user-profile",
                                "/user-management/change-password")
                        .authenticated()

                        .requestMatchers(
                                HttpMethod.POST,
                                "/user-management/data/get-user-by-usercode")
                        .authenticated()

                        .requestMatchers("/user-management/**")
                        .hasRole("ADMIN")

                        .requestMatchers("/api/admin/**")
                        .hasAnyRole("ADMIN", "CONTROLLER")

                        .requestMatchers("/api/applicants/**")
                        .hasRole("APPLICANT")

                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/combinations/for-applicant/**")
                        .authenticated()

                        .requestMatchers("/api/combinations/**")
                        .hasRole("INSTITUTE")

                        .requestMatchers("/api/data/eligibility/**")
                        .hasAnyRole("ADMIN", "CONTROLLER")

                        .requestMatchers("/api/notifications/**")
                        .authenticated()

                        .requestMatchers("/stream-data/**")
                        .hasAnyRole("ADMIN", "INSTITUTE", "APPLICANT")

                        .requestMatchers(
                                HttpMethod.GET,
                                "/applicants/documents/*")
                        .hasAnyRole("APPLICANT", "INSTITUTE")

                        .requestMatchers("/applicants/**")
                        .hasRole("APPLICANT")

                        .requestMatchers(
                                "/controller/admissions/**",
                                "/roadmap",
                                "/schedule-data/**",
                                "/mis/**",
                                "/controller/approvals/**",
                                "/programme-requests/admin/**",
                                "/department-requests/controller/**")
                        .hasAnyRole("ADMIN", "CONTROLLER")

                        .requestMatchers(
                                HttpMethod.GET,
                                "/step-template-data/templates/**")
                        .hasAnyRole("ADMIN", "CONTROLLER")

                        .requestMatchers(HttpMethod.POST, "/otp/**")
                        .permitAll()

                        .requestMatchers("/profile/**")
                        .authenticated()

                        .requestMatchers(HttpMethod.POST, "/role-data/**")
                        .hasRole("ADMIN")

                        .requestMatchers(
                                "/programme-requests/**",
                                "/department-requests/**",
                                "/admission-window/**",
                                "/institute/**")
                        .hasAnyRole("INSTITUTE", "CONTROLLER")

                        .requestMatchers(
                                "/admin/dashboard",
                                "/admin/institute-seat-summary",
                                "/admin/institute-seat-summary/**",
                                "/step-template-data/**",
                                "/schedule-management/step-templates")
                        .hasRole("ADMIN")

                        .requestMatchers(
                                "/institute-dashboard",
                                "/institute-registration-fee/**",
                                "/seat-reservations/page/**",
                                "/seat-reservations/**",
                                "/api/admission-window/**",
                                "/manage-programmes-data/**",
                                "/institute-pages/**",
                                "/institute/programmes/**",
                                "/api/institute/**",
                                "/institute/**",
                                "/programme-data/**",
                                "/institute-departments/**",
                                "/programmes-offered/**",
                                "/institute/status",
                                "/institute/correction/**",
                                "/institute/view-applications",
                                "/institute-notifications/**",
                                "/institute/profile",
                                "/institute/profile/update",
                                "/institute/seat-fee/**")
                        .hasRole("INSTITUTE")

                        .requestMatchers(
                                "/control-panel/**",
                                "/admission-criteria/page/**",
                                "/admission-criteria/data/**",
                                "/merit-list/**",
                                "/controller/**",
                                "/controller/seat-approvals/**",
                                "/eligibility/data/**",
                                "/seat-allotment/page/**",
                                "/seat-allotment-data/**",
                                "/mis/**")
                        .hasRole("CONTROLLER")

                        .requestMatchers("/role-data/**")
                        .authenticated()

                        .requestMatchers("/applicant/**")
                        .hasRole("APPLICANT")

                        .requestMatchers("/schedule-management/**")
                        .hasAnyRole("ADMIN", "CONTROLLER")

                        .requestMatchers(
                                "/menu",
                                "/dashboard",
                                "/admin/**",
                                "/secure/**",
                                "/role-management/**",
                                "institute-departments/**",
                                "/programmes-offered/**",
                                "/semesters/data/**",
                                "/subject-assignments/data/**",
                                "/programme-subjects/**",
                                "/subject-data/**",
                                "/seat-matrix/**",
                                "/admission-window/**",
                                "/admission-criterion/data/**",
                                "/programmes-offered/data/**",
                                "/seat-reservations/page/**",
                                "/seat-reservations/**",
                                "/grievances/**")
                        .authenticated()

                        .anyRequest().denyAll())

                .exceptionHandling(ex -> ex.authenticationEntryPoint(
                        (request, response, authException) -> {

                            String uri = request.getRequestURI();

                            if (uri.equals("/change-password-form")
                                    || isProtectedPath(uri)) {

                                response.sendRedirect(
                                        request.getContextPath() + "/login");
                            } else {
                                response.sendError(
                                        HttpServletResponse.SC_NOT_FOUND);
                            }
                        }))

                .formLogin(form -> form
                        .loginPage("/login")
                        .loginProcessingUrl("/login/process")
                        .permitAll()

                        .failureHandler((request, response, authException) -> {

                            String referer = request.getHeader("Referer");

                            if (referer != null
                                    && referer.contains("/institute-login")) {

                                response.sendRedirect(
                                        request.getContextPath()
                                                + "/institute-login?error");

                            } else if (referer != null
                                    && referer.contains("/applicants/login")) {

                                response.sendRedirect(
                                        request.getContextPath()
                                                + "/applicants/login?error");

                            } else {
                                response.sendRedirect(
                                        request.getContextPath()
                                                + "/login?error");
                            }
                        })

                        .successHandler(
                                customAuthenticationSuccessHandler))

                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .invalidateHttpSession(true)
                        .clearAuthentication(true)
                        .deleteCookies("JSESSIONID")
                        .logoutSuccessUrl("/"))

                .sessionManagement(sess -> sess
                        .sessionCreationPolicy(
                                SessionCreationPolicy.IF_REQUIRED)
                        .invalidSessionUrl("/")
                        .sessionFixation(session -> session.changeSessionId())
                        .maximumSessions(1)
                        .maxSessionsPreventsLogin(false)
                        .sessionRegistry(sessionRegistry())
                        .expiredUrl("/login?expired"))

                .headers(headers -> headers

                        .addHeaderWriter((request, response) -> {
                            response.setHeader(
                                    "Cross-Origin-Opener-Policy",
                                    "same-origin");

                            response.setHeader(
                                    "Cross-Origin-Embedder-Policy",
                                    "credentialless");

                            response.setHeader(
                                    "Cross-Origin-Resource-Policy",
                                    "same-origin");
                        })

                        .referrerPolicy(referrer -> referrer
                                .policy(ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))

                        .xssProtection(xss -> xss.headerValue(
                                XXssProtectionHeaderWriter.HeaderValue.ENABLED_MODE_BLOCK))

                        .httpStrictTransportSecurity(hsts -> hsts
                                .includeSubDomains(true)
                                .preload(true)
                                .maxAgeInSeconds(31536000))

                        .frameOptions(frame -> frame.sameOrigin())

                        .cacheControl(Customizer.withDefaults())

                        .contentTypeOptions(Customizer.withDefaults())

                        .contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'self'; "

                                + "script-src 'self' "
                                + "https://sdk.cashfree.com "
                                + "https://cdn.ux4g.gov.in "
                                + "https://cdn.jsdelivr.net; "

                                + "style-src 'self' "
                                + "https://cdn.ux4g.gov.in "
                                + "https://fonts.googleapis.com "
                                + "https://cdn.jsdelivr.net "
                                + "https://cdnjs.cloudflare.com; "

                                + "font-src 'self' data: "
                                + "https://fonts.gstatic.com "
                                + "https://cdn.ux4g.gov.in "
                                + "https://cdnjs.cloudflare.com "
                                + "https://cdn.jsdelivr.net; "

                                + "connect-src 'self' "
                                + "https://api.cashfree.com "
                                + "https://sandbox.cashfree.com; "

                                + "frame-src 'self' "
                                + "https://sdk.cashfree.com "
                                + "https://payments.cashfree.com "
                                + "https://payments-test.cashfree.com; "

                                + "img-src 'self' data: https:; "

                                + "form-action 'self' "
                                + "https://sandbox.cashfree.com "
                                + "https://payments-test.cashfree.com "
                                + "https://api.cashfree.com "
                                + "https://payments.cashfree.com; "

                                + "object-src 'none'; "
                                + "base-uri 'self'; "
                                + "frame-ancestors 'self';"))

                        .referrerPolicy(ref -> ref
                                .policy(ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN)));

        return http.build();
    }

    @Bean
    SpringSecurityDialect securityDialect() {
        return new SpringSecurityDialect();
    }

    private boolean isProtectedPath(String uri) {

        List<String> protectedPaths = List.of(
                "/admin/dashboard",
                "/admin",
                "/secure",
                "/home",
                "/institute-dashboard");

        return protectedPaths.stream().anyMatch(uri::startsWith);
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource() {

        return request -> {

            CorsConfiguration config = new CorsConfiguration();

            config.setAllowedOrigins(List.of(
                    "https://megdemo1.nic.in",
                    "http://localhost",
                    "http://10.179.2.80",
                    "https://mcap.nic.in"));

            config.setAllowedMethods(List.of(
                    "POST", "GET", "PUT", "DELETE", "OPTIONS"));

            config.setAllowedHeaders(List.of(
                    "Authorization",
                    "Content-Type",
                    "X-Requested-With",
                    "Accept",
                    "X-XSRF-TOKEN"));

            config.setAllowCredentials(true);

            return config;
        };
    }

    private AuthenticationManager getAuthenticationManager() {

        try {
            return authenticationConfiguration.getAuthenticationManager();
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Failed to obtain AuthenticationManager", e);
        }
    }
}
