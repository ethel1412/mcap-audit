package nic.meg.mcap.controllers;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.ObjectMapper;

import nic.meg.mcap.entities.Application;
import nic.meg.mcap.entities.Payment;
import nic.meg.mcap.entities.SeatAllotment;
import nic.meg.mcap.repositories.ApplicationRepository;
import nic.meg.mcap.repositories.PaymentRepository;
import nic.meg.mcap.repositories.SeatAllotmentRepository;
import nic.meg.mcap.services.ApplicationService;
import nic.meg.mcap.services.ApplicationSubmissionService;
import nic.meg.mcap.services.CounselingService;
import nic.meg.mcap.services.EligibilityCalculationService;
import nic.meg.mcap.services.PaymentService;

/**
 * Handles Cashfree server-to-server webhook events.
 *
 * Configure the webhook URL in the Cashfree Dashboard → Developers → Webhooks:
 *   https://yourdomain.com/webhook/cashfree
 *
 * Subscribe to:
 *   - PAYMENT_SUCCESS_WEBHOOK  (primary success event)
 *   - PAYMENT_FAILED_WEBHOOK
 *   - PAYMENT_USER_DROPPED_WEBHOOK
 *
 * This acts as a safety net for cases where the browser never makes it back to
 * /applicants/payment/payment-callback (tab closed, network drop, etc.) — mirrors
 * the role RazorpayWebhookController played for Razorpay.
 *
 * Security model:
 *  - CSRF-exempt in SecurityConfig (server-to-server, no browser session — see the
 *    "/webhook/razorpay" precedent already carved out there)
 *  - Permitted without authentication in SecurityConfig
 *  - Protected by HMAC-SHA256 signature verification on every request (Cashfree's
 *    x-webhook-signature / x-webhook-timestamp headers)
 *  - Idempotent: relies on the same finalize-once logic as PaymentController
 */
@RestController
@RequestMapping("/webhook")
public class CashfreeWebhookController {

    private static final Logger log = LoggerFactory.getLogger(CashfreeWebhookController.class);
    private static final String HMAC_ALGORITHM = "HmacSHA256";

    @Value("${cashfree.client.secret}")
    private String clientSecret;

    @Autowired private PaymentService                paymentService;
    @Autowired private PaymentRepository             paymentRepository;
    @Autowired private ApplicationRepository         applicationRepository;
    @Autowired private SeatAllotmentRepository       seatAllotmentRepository;
    @Autowired private ApplicationService            applicationService;
    @Autowired private ApplicationSubmissionService  submissionService;
    @Autowired private EligibilityCalculationService eligibilityCalculationService;
    @Autowired private CounselingService             counselingService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * Cashfree POSTs with:
     *   x-webhook-timestamp : unix timestamp (seconds) as a string
     *   x-webhook-signature : Base64( HMAC-SHA256( clientSecret, timestamp + rawBody ) )
     *   body                 : JSON event payload
     *
     * We always return 200 for a recognised, correctly-signed request — Cashfree
     * retries on any non-2xx response.
     */
    @PostMapping("/cashfree")
    public ResponseEntity<String> handleWebhook(
            @RequestBody String rawBody,
            @RequestHeader(value = "x-webhook-timestamp", required = false) String timestamp,
            @RequestHeader(value = "x-webhook-signature", required = false) String signature) {

        if (timestamp == null || signature == null || rawBody == null || rawBody.isEmpty()) {
            log.warn("Cashfree webhook: missing timestamp/signature/body");
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("Missing required fields");
        }

        if (!isSignatureValid(timestamp, rawBody, signature)) {
            log.warn("Cashfree webhook: invalid signature");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Invalid signature");
        }

        Map<String, Object> payload;
        try {
            //noinspection unchecked
            payload = objectMapper.readValue(rawBody, Map.class);
        } catch (Exception e) {
            log.warn("Cashfree webhook: could not parse payload", e);
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("Bad payload");
        }

        String eventType = (String) payload.get("type");
        log.info("Cashfree webhook received: type={}", eventType);

        if ("PAYMENT_SUCCESS_WEBHOOK".equals(eventType)) {
            try {
                @SuppressWarnings("unchecked")
                Map<String, Object> data  = (Map<String, Object>) payload.get("data");
                @SuppressWarnings("unchecked")
                Map<String, Object> order = (Map<String, Object>) data.get("order");
                @SuppressWarnings("unchecked")
                Map<String, Object> payment = (Map<String, Object>) data.get("payment");

                String orderId = (String) order.get("order_id");
                Object amountRaw = order.get("order_amount");
                double amount = amountRaw instanceof Number n ? n.doubleValue() : 0.0;
                String cfPaymentId = payment != null && payment.get("cf_payment_id") != null
                        ? String.valueOf(payment.get("cf_payment_id")) : null;

                if (orderId == null) {
                    log.warn("Cashfree webhook: PAYMENT_SUCCESS_WEBHOOK with no order_id");
                    return ResponseEntity.ok("Received");
                }

                if (isAlreadyFinalized(orderId)) {
                    log.info("Cashfree webhook: order {} already finalized — skipping", orderId);
                    return ResponseEntity.ok("Received");
                }

                paymentRepository.findByOrderId(orderId).ifPresent(p -> {
                    if (amount > 0) p.setAmount(amount);
                    paymentRepository.save(p);
                });

                try {
                    Map<String, Object> details = paymentService.fetchPaymentDetails(orderId);
                    paymentRepository.findByOrderId(orderId).ifPresent(p -> {
                        paymentService.enrichPaymentWithBankDetails(p, details);
                        paymentRepository.save(p);
                    });
                } catch (Exception e) {
                    log.warn("Cashfree webhook: could not enrich bank details for order {}", orderId, e);
                }

                paymentService.finalizePaymentRecord(orderId, cfPaymentId, null);
                paymentService.updatePaymentStatus(orderId, "PAYMENT_SUCCESS");

                if (orderId.startsWith("APP_")) {
                    handleApplicationPayment(orderId, amount, cfPaymentId);
                } else if (orderId.startsWith("SEAT_") || orderId.startsWith("SLIDEUP_")) {
                    handleSeatPayment(orderId);
                } else {
                    log.info("Cashfree webhook: unrecognised orderId prefix — orderId={}", orderId);
                }

            } catch (Exception e) {
                log.error("Cashfree webhook: error processing PAYMENT_SUCCESS_WEBHOOK", e);
            }
        }

        return ResponseEntity.ok("Received");
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Signature verification — signedStr = timestamp + rawBody (concatenation,
    // not JSON), signature = Base64( HMAC-SHA256( clientSecret, signedStr ) )
    // ─────────────────────────────────────────────────────────────────────────
    private boolean isSignatureValid(String timestamp, String rawBody, String receivedSig) {
        try {
            String signedStr = timestamp + rawBody;
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(clientSecret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            byte[] hash = mac.doFinal(signedStr.getBytes(StandardCharsets.UTF_8));
            String computed = Base64.getEncoder().encodeToString(hash);
            return constantTimeEquals(computed, receivedSig);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Constant-time string equality — prevents timing side-channel attacks
     * where an attacker could deduce the correct signature one byte at a time
     * by measuring response times.
     */
    private boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) return false;
        byte[] aBytes = a.getBytes(StandardCharsets.UTF_8);
        byte[] bBytes = b.getBytes(StandardCharsets.UTF_8);
        if (aBytes.length != bBytes.length) return false;
        int diff = 0;
        for (int i = 0; i < aBytes.length; i++) diff |= aBytes[i] ^ bBytes[i];
        return diff == 0;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Finalization — mirrors PaymentController's finalizeSuccessfulPayment so
    // whichever path (browser callback or this webhook) arrives first "wins"
    // and the other becomes a no-op via isAlreadyFinalized().
    // ─────────────────────────────────────────────────────────────────────────

    private void handleApplicationPayment(String orderId, double amount, String cfPaymentId) {
        Long        applicationId = Long.parseLong(orderId.split("_")[1]);
        Application app           = applicationRepository.findById(applicationId).orElseThrow();
        String      applicantNo   = app.getApplicant().getApplicantNo();

        BigDecimal amountPaid = amount > 0 ? BigDecimal.valueOf(amount) : null;
        applicationService.confirmPayment(applicationId, applicantNo, amountPaid);

        app = applicationRepository.findById(applicationId).orElseThrow();
        // "WH_" prefix marks this was finalised by webhook, not the browser callback
        String txId = "WH_" + (cfPaymentId != null ? cfPaymentId : orderId);
        app.setTransactionId(txId.length() > 100 ? txId.substring(0, 100) : txId);
        applicationRepository.save(app);

        submissionService.finalizeApplicationSubmission(app);
        eligibilityCalculationService.calculateAndSaveEligibility(app);
    }

    private void handleSeatPayment(String orderId) {
        Long          allotmentId = Long.parseLong(orderId.split("_")[1]);
        SeatAllotment allotment   = seatAllotmentRepository.findById(allotmentId).orElseThrow();
        String        applicantNo = allotment.getApplicant().getApplicantNo();

        if (orderId.startsWith("SLIDEUP_")) {
            counselingService.slideUpAllotment(applicantNo, allotmentId);
            log.info("Webhook: Slide Up fee confirmed — allotment={} applicant={}", allotmentId, applicantNo);
        } else {
            counselingService.acceptAllotment(applicantNo, allotmentId);
            log.info("Webhook: seat accepted — allotment={} applicant={}", allotmentId, applicantNo);
        }
    }

    /**
     * Returns true if this order was already processed (by the browser callback
     * path or an earlier webhook delivery), so we don't double-apply finalization.
     */
    private boolean isAlreadyFinalized(String orderId) {
        Optional<Payment> payment = paymentRepository.findByOrderId(orderId);
        return payment.map(p -> "PAYMENT_SUCCESS".equals(p.getStatus())).orElse(false);
    }
}
