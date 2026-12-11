
package nic.meg.mcap.controllers;

import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import nic.meg.mcap.dto.request.OTPRequestDTO;
import nic.meg.mcap.entities.User;
import nic.meg.mcap.repositories.UserRepository;
import nic.meg.mcap.services.OtpService;

@RestController
@RequestMapping("/otp")
@RequiredArgsConstructor
public class OtpController {

    private final OtpService otpService;
    private final UserRepository userRepository;
    private final SessionAuthenticationStrategy sessionAuthenticationStrategy;

    @PostMapping(value = "/send-otp", produces = "application/json")
    @ResponseBody
    public ResponseEntity<?> sendOtp(
            @Valid @RequestBody OTPRequestDTO otpDTO,
            HttpServletRequest request) {

        String expectedCaptcha =
                (String) request.getSession().getAttribute("captchaText");

        if (expectedCaptcha == null || otpDTO.getCaptcha() == null
                || !expectedCaptcha.equalsIgnoreCase(otpDTO.getCaptcha())) {

            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Invalid captcha",
                    "errorCode", "INVALID_CAPTCHA"));
        }

        request.getSession().removeAttribute("captchaText");

        otpService.generateOtp(otpDTO);

        return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "SMS sent successfully",
                "errorCode", "OTP_SENT"));
    }

    @PostMapping("/verify-otp")
    public ResponseEntity<?> verifyOtp(
            @Valid @RequestBody OTPRequestDTO otpDTO,
            HttpServletRequest request) {

        String expectedCaptcha =
                (String) request.getSession().getAttribute("captchaText");

        if (expectedCaptcha == null || otpDTO.getCaptcha() == null
                || !expectedCaptcha.equalsIgnoreCase(otpDTO.getCaptcha())) {

            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Invalid captcha"));
        }

        request.getSession().removeAttribute("captchaText");

        boolean isValid = otpService.verifyOtp(otpDTO);

        if (isValid) {

            if (otpDTO.getPurpose()
                    == nic.meg.mcap.enums.OtpPurpose.PAYMENT_VERIFICATION) {

                String identifier =
                        otpDTO.getCountryCode().trim()
                        + otpDTO.getPhoneNumber().trim();

                request.getSession().setAttribute(
                        "PAYMENT_OTP_VERIFIED_IDENTIFIER", identifier);

                request.getSession().setAttribute(
                        "PAYMENT_OTP_VERIFIED_AT",
                        java.time.Instant.now());
            }

            return ResponseEntity.ok(
                    Map.of("status", "OTP_VERIFIED"));
        }

        return ResponseEntity.badRequest().body(Map.of(
                "status", "INVALID_OTP",
                "message", "Invalid or expired OTP"));
    }

    @PostMapping("/verify-login-otp")
    public ResponseEntity<?> verifyLoginOtp(
            @Valid @RequestBody OTPRequestDTO otpDTO,
            HttpServletRequest request,
            HttpServletResponse response) {

        // Check the pending login session.
        HttpSession session = request.getSession(false);

        if (session == null) {
            return ResponseEntity.badRequest().body(Map.of(
                    "status", "SESSION_EXPIRED",
                    "message", "Login session expired"));
        }

        String username =
                (String) session.getAttribute("PENDING_LOGIN_USER");

        String phoneNumber =
                (String) session.getAttribute("PENDING_OTP_PHONE");

        if (username == null || phoneNumber == null) {
            return ResponseEntity.badRequest().body(Map.of(
                    "status", "SESSION_EXPIRED",
                    "message", "Login session expired"));
        }

        // Prepare OTP verification request.
        OTPRequestDTO verifyDto = new OTPRequestDTO();

        verifyDto.setCountryCode("+91");
        verifyDto.setPhoneNumber(phoneNumber);
        verifyDto.setOtp(otpDTO.getOtp());
        verifyDto.setPurpose(otpDTO.getPurpose());

        // Verify login OTP.
        boolean isValid = otpService.verifyOtp(verifyDto);

        if (!isValid) {
            return ResponseEntity.badRequest().body(Map.of(
                    "status", "INVALID_OTP",
                    "message", "Invalid or expired OTP"));
        }

        // Fetch the authenticated user.
        User user = userRepository.findByUsername(username)
                .orElseThrow();

        // Build the authentication object.
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(
                        user,
                        null,
                        user.getAuthorities());

        /*
         * Apply concurrent-session control.
         * A previous session for this username will be expired,
         * and this newly authenticated session will be registered.
         */
        sessionAuthenticationStrategy.onAuthentication(
                auth, request, response);

        // Create and store the authenticated security context.
        session = request.getSession(false);

        if (session == null) {
            return ResponseEntity.badRequest().body(Map.of(
                    "status", "SESSION_EXPIRED",
                    "message", "Login session expired"));
        }

        SecurityContext context =
                SecurityContextHolder.createEmptyContext();

        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);

        session.setAttribute(
                HttpSessionSecurityContextRepository
                        .SPRING_SECURITY_CONTEXT_KEY,
                context);

        // Remove pending login information.
        session.removeAttribute("PENDING_LOGIN_USER");
        session.removeAttribute("PENDING_OTP_PHONE");

        // Determine the redirect destination.
        String redirectUrl = "/admin/dashboard";

        if (user.getAuthorities().stream().anyMatch(
                authority -> authority.getAuthority()
                        .equals("ROLE_CONTROLLER"))) {

            redirectUrl = "/control-panel/dashboard";
        }

        return ResponseEntity.ok(Map.of(
                "status", "LOGIN_SUCCESS",
                "redirectUrl", redirectUrl));
    }

    @PostMapping("/clear-otp")
    public ResponseEntity<String> clearOtp(
            @RequestParam String applicationNo) {

        otpService.clearOtp(applicationNo);

        return ResponseEntity.ok(
                "OTP cleared for applicationNo: " + applicationNo);
    }
}
