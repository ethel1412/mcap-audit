
package nic.meg.mcap.controllers;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import nic.meg.mcap.dto.request.OTPRequestDTO;
import nic.meg.mcap.dto.response.SmsResponse;
import nic.meg.mcap.entities.Applicant;
import nic.meg.mcap.entities.User;
import nic.meg.mcap.enums.OtpPurpose;
import nic.meg.mcap.repositories.ApplicantRepository;
import nic.meg.mcap.repositories.UserRepository;
import nic.meg.mcap.services.OtpService;
import nic.meg.mcap.utils.SecurityConstants;
import nic.meg.mcap.utils.RSAUtil;

@RestController
@RequestMapping("/reset-password")
public class ForgotPasswordController {

    private static final String PENDING_USER =
            "PENDING_PASSWORD_RESET_USER";

    private static final String VERIFIED_USER =
            "VERIFIED_PASSWORD_RESET_USER";

    private static final String VERIFIED_AT =
            "PASSWORD_RESET_VERIFIED_AT";

    private static final String RESET_PHONE =
            "PASSWORD_RESET_PHONE";

    private static final String RESET_COUNTRY_CODE =
            "PASSWORD_RESET_COUNTRY_CODE";

    private static final long RESET_VERIFICATION_TTL_SECONDS = 600;

    private final ApplicantRepository applicantRepository;
    private final UserRepository userRepository;
    private final OtpService otpService;
    private final PasswordEncoder passwordEncoder;
    private final RSAUtil rsaUtil;

    public ForgotPasswordController(
            ApplicantRepository applicantRepository,
            UserRepository userRepository,
            OtpService otpService,
            PasswordEncoder passwordEncoder,
            RSAUtil rsaUtil) {

        this.applicantRepository = applicantRepository;
        this.userRepository = userRepository;
        this.otpService = otpService;
        this.passwordEncoder = passwordEncoder;
        this.rsaUtil = rsaUtil;
    }

    @PostMapping("/request-otp")
    public ResponseEntity<?> requestOtp(
            @RequestBody Map<String, String> body,
            HttpServletRequest request) {

        HttpSession session = request.getSession();

        if (!validateCaptcha(body.get("captcha"), session)) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Invalid or expired CAPTCHA."));
        }

        String firstName = clean(body.get("firstName"));
        String phoneNumber = clean(body.get("phoneNumber"));
        String email = clean(body.get("email"));
        String dateOfBirthText = clean(body.get("dateOfBirth"));

        if (firstName.isEmpty()
                || phoneNumber.isEmpty()
                || dateOfBirthText.isEmpty()) {

            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Please enter all required applicant details."));
        }

        LocalDate dateOfBirth;

        try {
            dateOfBirth = LocalDate.parse(dateOfBirthText);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Invalid date of birth."));
        }

        List<Applicant> applicants;

        if (!email.isEmpty()) {

            applicants = applicantRepository.findDuplicateWithEmail(
                    firstName,
                    dateOfBirth,
                    phoneNumber,
                    email);

        } else {

            applicants = applicantRepository.findDuplicateWithoutEmail(
                    firstName,
                    dateOfBirth,
                    phoneNumber);
        }

        if (applicants.size() != 1) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Applicant details could not be verified. Please check your details or contact support."));
        }

        Applicant applicant = applicants.get(0);

        User user = applicant.getUser();

        if (user == null
                || applicant.getPhoneNumber() == null
                || applicant.getPhoneNumber().isBlank()) {

            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Applicant details could not be verified. Please contact support."));
        }

        String registeredPhone = applicant.getPhoneNumber().trim();

        String countryCode = applicant.getCountryPhoneCode();

        if (countryCode == null || countryCode.isBlank()) {
            countryCode = "+91";
        }

        countryCode = countryCode.trim();

        OTPRequestDTO otpDTO = new OTPRequestDTO();

        otpDTO.setCountryCode(countryCode);
        otpDTO.setPhoneNumber(registeredPhone);
        otpDTO.setPurpose(OtpPurpose.FORGOT_PASSWORD);

        try {

            SmsResponse smsResponse = otpService.generateOtp(otpDTO);

            if (smsResponse == null
                    || !Boolean.TRUE.equals(smsResponse.getSuccess())) {

                return ResponseEntity.status(
                        HttpStatus.SERVICE_UNAVAILABLE)
                        .body(Map.of(
                                "success", false,
                                "message", "Unable to send OTP. Please try again later."));
            }

            // Clear any previous password-reset verification.
            clearResetSession(session);

            session.setAttribute(PENDING_USER, user.getUserId());
            session.setAttribute(RESET_PHONE, registeredPhone);
            session.setAttribute(RESET_COUNTRY_CODE, countryCode);

            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "message", "OTP request processed. Use the OTP sent to your registered mobile number."));

        } catch (IllegalStateException e) {

            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Too many OTP requests. Please try again later."));

        } catch (Exception e) {

            return ResponseEntity.status(
                    HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of(
                            "success", false,
                            "message", "Unable to process OTP request. Please try again later."));
        }
    }

    @PostMapping("/verify-otp")
    public ResponseEntity<?> verifyOtp(
            @RequestBody Map<String, String> body,
            HttpServletRequest request) {

        HttpSession session = request.getSession(false);

        if (session == null
                || session.getAttribute(PENDING_USER) == null) {

            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Your reset session has expired. Please start again."));
        }

        // Require a fresh CAPTCHA for OTP verification too.
        if (!validateCaptcha(body.get("captcha"), session)) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Invalid or expired CAPTCHA."));
        }

        String otp = clean(body.get("otp"));

        if (!otp.matches("^\\d{6}$")) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Enter a valid six-digit OTP."));
        }

        String phoneNumber =
                (String) session.getAttribute(RESET_PHONE);

        String countryCode =
                (String) session.getAttribute(RESET_COUNTRY_CODE);

        if (phoneNumber == null || countryCode == null) {

            clearResetSession(session);

            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Your reset session has expired. Please start again."));
        }

        OTPRequestDTO otpDTO = new OTPRequestDTO();

        otpDTO.setCountryCode(countryCode);
        otpDTO.setPhoneNumber(phoneNumber);
        otpDTO.setPurpose(OtpPurpose.FORGOT_PASSWORD);
        otpDTO.setOtp(otp);

        try {

            boolean valid = otpService.verifyOtp(otpDTO);

            if (!valid) {
                return ResponseEntity.badRequest().body(Map.of(
                        "success", false,
                        "message", "Invalid or expired OTP."));
            }

            session.setAttribute(
                    VERIFIED_USER,
                    session.getAttribute(PENDING_USER));

            session.setAttribute(
                    VERIFIED_AT,
                    Instant.now());

            session.removeAttribute(PENDING_USER);
            session.removeAttribute(RESET_PHONE);
            session.removeAttribute(RESET_COUNTRY_CODE);

            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "message", "OTP verified successfully. You can now reset your password."));

        } catch (Exception e) {

            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Unable to verify OTP."));
        }
    }

    @PostMapping("/complete")
    public ResponseEntity<?> completeReset(
            @RequestBody Map<String, String> body,
            HttpServletRequest request) {

        HttpSession session = request.getSession(false);

        if (session == null
                || session.getAttribute(VERIFIED_USER) == null
                || session.getAttribute(VERIFIED_AT) == null) {

            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of(
                            "success", false,
                            "message", "Please verify your OTP before resetting your password."));
        }

        Instant verifiedAt =
                (Instant) session.getAttribute(VERIFIED_AT);

        if (verifiedAt.plusSeconds(RESET_VERIFICATION_TTL_SECONDS)
                .isBefore(Instant.now())) {

            clearResetSession(session);

            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of(
                            "success", false,
                            "message", "Password reset verification expired. Please start again."));
        }

        // Receive RSA-encrypted password values.
        String encryptedNewPassword = body.get("newPassword");
        String encryptedConfirmPassword = body.get("confirmPassword");

        if (encryptedNewPassword == null
                || encryptedConfirmPassword == null
                || encryptedNewPassword.isBlank()
                || encryptedConfirmPassword.isBlank()) {

            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Both password fields are required."));
        }

        // Decrypt passwords before comparison and validation.
        String newPassword;
        String confirmPassword;

        try {

            newPassword = rsaUtil.decrypt(encryptedNewPassword);
            confirmPassword = rsaUtil.decrypt(encryptedConfirmPassword);

        } catch (Exception e) {

            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Unable to process the password. Please try again."));
        }

        if (newPassword == null
                || confirmPassword == null
                || !newPassword.equals(confirmPassword)) {

            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Passwords do not match."));
        }

        // Validate the decrypted plaintext password.
        if (!newPassword.matches(SecurityConstants.PASSWORD_REGEX)) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Password must be 8–50 characters and contain uppercase, lowercase, number, special character, and no spaces."));
        }

        Integer userId =
                (Integer) session.getAttribute(VERIFIED_USER);

        User user = userRepository.findByUserId(userId)
                .orElse(null);

        if (user == null) {

            clearResetSession(session);

            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "User account could not be found."));
        }

        // Store only the BCrypt hash, never the plaintext password.
        user.setPassword(passwordEncoder.encode(newPassword));
        user.setPasswordChangeRequired(false);

        userRepository.save(user);

        // Consume the verified reset session after successful reset.
        clearResetSession(session);

        return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "Password reset successful. Please login."));
    }

    private boolean validateCaptcha(
            String submittedCaptcha,
            HttpSession session) {

        String expectedCaptcha =
                (String) session.getAttribute("captchaText");

        // CAPTCHA is single-use.
        session.removeAttribute("captchaText");

        return expectedCaptcha != null
                && submittedCaptcha != null
                && expectedCaptcha.equalsIgnoreCase(
                        submittedCaptcha.trim());
    }

    private void clearResetSession(HttpSession session) {

        session.removeAttribute(PENDING_USER);
        session.removeAttribute(VERIFIED_USER);
        session.removeAttribute(VERIFIED_AT);
        session.removeAttribute(RESET_PHONE);
        session.removeAttribute(RESET_COUNTRY_CODE);
    }

    private String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
