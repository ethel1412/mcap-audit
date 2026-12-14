package nic.meg.mcap.services.impl;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;

import nic.meg.mcap.dto.request.OTPRequestDTO;
import nic.meg.mcap.dto.response.SmsResponse;
import nic.meg.mcap.entities.OtpToken;
import nic.meg.mcap.enums.OtpPurpose;
import nic.meg.mcap.enums.OtpStatus;
import nic.meg.mcap.enums.SmsTemplate;
import nic.meg.mcap.exception.InvalidIdentifierException;
import nic.meg.mcap.repositories.OtpTokenRepository;
import nic.meg.mcap.services.OtpService;
import nic.meg.mcap.utils.SmsSender;
import nic.meg.mcap.utils.Validator;

@Service
public class OtpServiceImpl implements OtpService {

    private final OtpTokenRepository repo;

    private static final SecureRandom RNG = new SecureRandom();

    private static final Duration OTP_TTL = Duration.ofMinutes(5);
    private static final int MAX_ATTEMPTS = 5;
    private static final int RATE_LIMIT_COUNT = 5;
    private static final Duration RATE_LIMIT_WINDOW = Duration.ofMinutes(15);

    private static final Logger logger =
            LoggerFactory.getLogger(OtpServiceImpl.class);

    @Value("${otp.test-mode:false}")
    private boolean otpTestMode;

    @Value("${otp.test-mode.fixed-code:}")
    private String otpTestModeFixedCode;

    @Autowired
    private SmsSender smsSender;

    public OtpServiceImpl(OtpTokenRepository repo) {
        this.repo = repo;
    }

    /**
     * Preserve the existing OTP storage behaviour for all current flows.
     * Forgot-password OTPs get their own purpose so they cannot be
     * confused with login, registration or payment OTPs.
     */
    private OtpPurpose getStoragePurpose(OtpPurpose requestedPurpose) {

        if (requestedPurpose == OtpPurpose.FORGOT_PASSWORD) {
            return OtpPurpose.FORGOT_PASSWORD;
        }

        return OtpPurpose.REGISTRATION;
    }

    @Override
    @Transactional
    public SmsResponse generateOtp(OTPRequestDTO otpDTO) {

        if (otpDTO == null || otpDTO.getPurpose() == null) {
            throw new IllegalArgumentException("OTP purpose is required.");
        }

        String validIdentifier = "";

        boolean validMobile =
                Validator.isMobile(otpDTO.getPhoneNumber());

        boolean validEmail =
                otpDTO.getEmail() != null
                && !otpDTO.getEmail().isBlank()
                && Validator.isEmail(otpDTO.getEmail());

        if (!validMobile && !validEmail) {
            throw new InvalidIdentifierException(
                    "Invalid mobile number or email");
        }

        if (otpDTO.getPhoneNumber() != null
                && Validator.isCountryCode(otpDTO.getCountryCode())) {

            validIdentifier =
                    otpDTO.getCountryCode().trim()
                    + otpDTO.getPhoneNumber().trim();
        }

        if (validIdentifier.isBlank()) {
            throw new InvalidIdentifierException(
                    "A valid mobile number and country code are required.");
        }

        OtpPurpose storagePurpose =
                getStoragePurpose(otpDTO.getPurpose());

        Instant now = Instant.now();
        Instant windowStart = now.minus(RATE_LIMIT_WINDOW);

        long issued =
                repo.countByIdentifierAndPurposeAndCreatedAtAfter(
                        validIdentifier,
                        storagePurpose,
                        windowStart);

        if (issued >= RATE_LIMIT_COUNT) {
            throw new IllegalStateException(
                    "Too many OTP requests. Please try again later.");
        }

        // Expire previous active OTPs for this purpose.
        repo.findByIdentifierAndPurposeAndStatus(
                validIdentifier,
                storagePurpose,
                OtpStatus.ACTIVE)
                .forEach(token -> token.setStatus(OtpStatus.EXPIRED));

        String otp = generate6();

        // Test mode: do not contact the SMS gateway.
        if (otpTestMode) {

            if (otpTestModeFixedCode == null
                    || !otpTestModeFixedCode.matches("\\d{6}")) {

                logger.error(
                        "OTP test mode is enabled but the configured fixed code is invalid.");

                return new SmsResponse(
                        false,
                        "OTP test mode misconfigured",
                        "TEST_MODE_MISCONFIGURED");
            }

            logger.warn(
                    "OTP TEST MODE ACTIVE. SMS is disabled for identifier {}.",
                    validIdentifier);

            OtpToken testToken = OtpToken.builder()
                    .identifier(validIdentifier)
                    .code(otpTestModeFixedCode)
                    .purpose(storagePurpose)
                    .status(OtpStatus.ACTIVE)
                    .createdAt(now)
                    .expiresAt(now.plus(OTP_TTL))
                    .attempts(0)
                    .maxAttempts(MAX_ATTEMPTS)
                    .build();

            repo.save(testToken);

            return new SmsResponse(
                    true,
                    "OTP test mode: use the configured fixed code",
                    "OTP_SENT_TEST_MODE");
        }

        // Normal production SMS flow.
        try {

            boolean sent = smsSender.sendSms(
                    SmsTemplate.OTP,
                    validIdentifier,
                    otp,
                    "05");

            if (!sent) {
                return new SmsResponse(
                        false,
                        "SMS failed to send",
                        "SMS_FAILED");
            }

            OtpToken token = OtpToken.builder()
                    .identifier(validIdentifier)
                    .code(otp)
                    .purpose(storagePurpose)
                    .status(OtpStatus.ACTIVE)
                    .createdAt(now)
                    .expiresAt(now.plus(OTP_TTL))
                    .attempts(0)
                    .maxAttempts(MAX_ATTEMPTS)
                    .build();

            repo.save(token);

            return new SmsResponse(
                    true,
                    "SMS sent successfully",
                    "OTP_SENT");

        } catch (ResourceAccessException e) {

            logger.error("SMS gateway is not reachable.", e);

            return new SmsResponse(
                    false,
                    "SMS gateway not reachable",
                    "GATEWAY_DOWN");

        } catch (HttpStatusCodeException e) {

            logger.error("SMS gateway returned an error.", e);

            return new SmsResponse(
                    false,
                    "SMS gateway error: " + e.getStatusCode(),
                    "GATEWAY_ERROR");

        } catch (Exception e) {

            logger.error("Failed to send OTP.", e);

            return new SmsResponse(
                    false,
                    "Failed to send OTP",
                    "UNKNOWN_ERROR");
        }
    }

    @Override
    @Transactional
    public boolean verifyOtp(OTPRequestDTO otpDTO) {

        if (otpDTO == null || otpDTO.getPurpose() == null) {
            throw new IllegalArgumentException("OTP purpose is required.");
        }

        if (!Validator.isMobile(otpDTO.getPhoneNumber())
                || !Validator.isCountryCode(otpDTO.getCountryCode())) {

            throw new InvalidIdentifierException(
                    "Invalid mobile number.");
        }

        String identifier =
                otpDTO.getCountryCode().trim()
                + otpDTO.getPhoneNumber().trim();

        OtpPurpose verificationPurpose =
                getStoragePurpose(otpDTO.getPurpose());

        Optional<OtpToken> opt =
                repo.findTopByIdentifierAndPurposeOrderByCreatedAtDesc(
                        identifier,
                        verificationPurpose);

        if (opt.isEmpty()) {
            return false;
        }

        OtpToken token = opt.get();

        if (token.getStatus() != OtpStatus.ACTIVE) {
            return false;
        }

        Instant now = Instant.now();

        if (now.isAfter(token.getExpiresAt())) {
            token.setStatus(OtpStatus.EXPIRED);
            repo.save(token);
            return false;
        }

        if (token.getAttempts() >= token.getMaxAttempts()) {
            token.setStatus(OtpStatus.BLOCKED);
            repo.save(token);
            return false;
        }

        String userOtp =
                otpDTO.getOtp() != null
                        ? otpDTO.getOtp().trim()
                        : "";

        if (token.getCode().equals(userOtp)) {

            token.setStatus(OtpStatus.CONSUMED);
            token.setConsumedAt(now);

            repo.save(token);

            return true;
        }

        token.setAttempts(token.getAttempts() + 1);

        if (token.getAttempts() >= token.getMaxAttempts()) {
            token.setStatus(OtpStatus.BLOCKED);
        }

        repo.save(token);

        return false;
    }

    @Override
    @Transactional
    public void clearOtp(String mobile) {

        String normalizedMobile = normalizeMobile(mobile);

        repo.findByIdentifierAndPurposeAndStatus(
                normalizedMobile,
                OtpPurpose.APPLICANT_LOGIN,
                OtpStatus.ACTIVE)
                .forEach(token -> token.setStatus(OtpStatus.EXPIRED));
    }

    @Scheduled(cron = "0 0 * * * *")
    @Transactional
    public void cleanupExpired() {

        repo.deleteByStatusAndExpiresAtBefore(
                OtpStatus.EXPIRED,
                Instant.now().minus(Duration.ofDays(1)));
    }

    private static String generate6() {

        int number = RNG.nextInt(900_000) + 100_000;

        return Integer.toString(number);
    }

    private static String normalizeMobile(String value) {

        if (value == null) {
            return "";
        }

        String digits = value.replaceAll("\\D", "");

        return digits.length() > 10
                ? digits.substring(digits.length() - 10)
                : digits;
    }
}