package nic.meg.mcap.services.impl;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import nic.meg.mcap.entities.Payment;
import nic.meg.mcap.repositories.PaymentRepository;
import nic.meg.mcap.services.PaymentService;

/**
 * Cashfree Payment Gateway (PG) integration — Orders API v2023-08-01.
 *
 * Active gateway. Razorpay logic is preserved, disabled, in
 * {@link RazorpayPaymentServiceImpl} — see that file to switch back.
 *
 * Flow:
 *  1. createOrder()      → POST /pg/orders                → returns payment_session_id
 *  2. Frontend            → Cashfree Drop-in Checkout JS (cashfree.js v3) opens using
 *                            the session id, then redirects the browser to our
 *                            return_url with ?order_id=... on completion.
 *  3. payment-status page → fetchPaymentStatus() re-confirms order_status server-side
 *                            before finalizing (never trust the redirect alone).
 *  4. CashfreeWebhookController → safety net for the case where the browser never
 *                            makes it back (tab closed, network drop, etc.).
 */
@Service
public class PaymentServiceImpl implements PaymentService {

    private static final String ORDERS_URL = "https://sandbox.cashfree.com/pg/orders";
    private static final String API_VERSION = "2023-08-01";
    private static final String HMAC_ALGORITHM = "HmacSHA256";

    @Value("${cashfree.client.id}")
    private String clientId;

    @Value("${cashfree.client.secret}")
    private String clientSecret;

    @Autowired
    private RestTemplate restTemplate;

    @Autowired
    private PaymentRepository paymentRepository;

    // ─────────────────────────────────────────────────────────────────────
    // 1. CREATE ORDER — called before showing the Cashfree Drop-in checkout
    // ─────────────────────────────────────────────────────────────────────
    @Override
    @SuppressWarnings("unchecked")
    public Map<String, String> createOrder(Double amount, String customerId, String customerName,
                                           String customerEmail, String customerPhone,
                                           String returnUrl, String orderId) {

        Map<String, Object> customerDetails = Map.of(
                "customer_id", sanitizeCustomerId(customerId),
                "customer_name", customerName,
                "customer_email", customerEmail,
                "customer_phone", customerPhone
        );

        Map<String, Object> orderMeta = Map.of(
                "return_url", returnUrl + (returnUrl.contains("?") ? "&" : "?") + "order_id={order_id}"
        );

        Map<String, Object> request = Map.of(
                "order_id", orderId,
                "order_amount", amount,
                "order_currency", "INR",
                "customer_details", customerDetails,
                "order_meta", orderMeta
        );

        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(request, getHeaders());
        ResponseEntity<Map> response = restTemplate.postForEntity(ORDERS_URL, entity, Map.class);

        Map<String, Object> body = response.getBody();
        if (body == null || !body.containsKey("payment_session_id")) {
            throw new RuntimeException("Invalid response from Cashfree: " + body);
        }

        String sessionId = (String) body.get("payment_session_id");

        Payment payment = new Payment();
        payment.setOrderId(orderId);
        payment.setPaymentSessionId(sessionId);
        payment.setAmount(amount);
        payment.setCurrency("INR");
        payment.setCustomerId(customerId);
        payment.setStatus("CREATED");
        payment.setCreatedAt(LocalDateTime.now());
        paymentRepository.save(payment);

        // "orderId" is kept for API-shape parity with the interface / callers —
        // for Cashfree, our internal orderId IS the Cashfree order_id (we set it above).
        return Map.of(
                "orderId", orderId,
                "sessionId", sessionId,
                "receiptId", orderId
        );
    }

    // ─────────────────────────────────────────────────────────────────────
    // 2. FETCH PAYMENT STATUS (order-level)
    //    Cashfree order statuses: ACTIVE | PAID | EXPIRED | TERMINATED
    //    Normalised into the same internal vocabulary the app already uses.
    // ─────────────────────────────────────────────────────────────────────
    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Object> fetchPaymentStatus(String orderId) {
        String url = ORDERS_URL + "/" + orderId;
        HttpEntity<Void> entity = new HttpEntity<>(getHeaders());
        ResponseEntity<Map> response = restTemplate.exchange(url, HttpMethod.GET, entity, Map.class);
        Map<String, Object> body = response.getBody();

        if (body != null && body.containsKey("order_status")) {
            String cfStatus = (String) body.get("order_status");
            String internalStatus = switch (cfStatus) {
                case "PAID" -> "PAYMENT_SUCCESS";
                case "ACTIVE" -> "PAYMENT_ATTEMPTED";
                case "EXPIRED", "TERMINATED" -> "PAYMENT_FAILED";
                default -> cfStatus;
            };
            paymentRepository.findByOrderId(orderId)
                    .ifPresent(p -> updatePaymentStatus(orderId, internalStatus));

            // Normalise the field name so callers can read body.get("status") the same
            // way the previous Razorpay implementation exposed body.get("status").
            body.put("status", cfStatus);
        }

        return body;
    }

    // ─────────────────────────────────────────────────────────────────────
    // 3. FETCH PAYMENT DETAILS (payment-level)
    //    GET /pg/orders/{order_id}/payments — returns a LIST (an order can have
    //    multiple payment attempts). We take the most recent SUCCESS entry.
    // ─────────────────────────────────────────────────────────────────────
    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Object> fetchPaymentDetails(String orderId) {
        String url = ORDERS_URL + "/" + orderId + "/payments";
        HttpEntity<Void> entity = new HttpEntity<>(getHeaders());
        ResponseEntity<List> response = restTemplate.exchange(url, HttpMethod.GET, entity, List.class);
        List<Map<String, Object>> attempts = response.getBody();

        if (attempts == null) return null;

        return attempts.stream()
                .filter(a -> "SUCCESS".equals(a.get("payment_status")))
                .findFirst()
                .orElse(attempts.isEmpty() ? null : attempts.get(0));
    }

    // ─────────────────────────────────────────────────────────────────────
    // 4. VERIFY PAYMENT SIGNATURE
    //    Cashfree's Drop-in Checkout does not return a client-side HMAC to verify
    //    (unlike Razorpay's handler callback) — the browser is simply redirected
    //    to return_url with ?order_id=..., which is untrusted input. Server-side
    //    trust comes from re-querying fetchPaymentStatus()/fetchPaymentDetails()
    //    directly against Cashfree's API — see PaymentController#paymentStatus.
    //    This method is retained to satisfy the interface and always returns
    //    false so it can never be mistaken for a real verification path.
    // ─────────────────────────────────────────────────────────────────────
    @Override
    public boolean verifyPaymentSignature(String orderId, String paymentId, String signature) {
        return false;
    }

    // ─────────────────────────────────────────────────────────────────────
    // 5. UPDATE PAYMENT STATUS — gateway-agnostic
    // ─────────────────────────────────────────────────────────────────────
    @Override
    public void updatePaymentStatus(String orderId, String status) {
        Payment payment = paymentRepository.findByOrderId(orderId)
                .orElseThrow(() -> new RuntimeException("Order not found: " + orderId));
        payment.setStatus(status);
        payment.setUpdatedAt(LocalDateTime.now());
        paymentRepository.save(payment);
    }

    // ─────────────────────────────────────────────────────────────────────
    // 6. FINALIZE PAYMENT RECORD
    //    Called only after fetchPaymentStatus() has confirmed order_status=PAID
    //    against Cashfree's servers. Enriches with payment-level bank details.
    // ─────────────────────────────────────────────────────────────────────
    @Override
    public void finalizePaymentRecord(String orderId, String cfPaymentId, String unusedSignature) {
        paymentRepository.findByOrderId(orderId).ifPresent(p -> {
            if (cfPaymentId != null) p.setCfPaymentId(cfPaymentId);
            p.setUpdatedAt(LocalDateTime.now());

            try {
                Map<String, Object> details = fetchPaymentDetails(orderId);
                enrichPaymentWithBankDetails(p, details);
            } catch (Exception e) {
                // Non-fatal — bank details can be backfilled later
            }

            paymentRepository.save(p);
        });
    }

    // ─────────────────────────────────────────────────────────────────────
    // 7. ENRICH PAYMENT WITH BANK DETAILS
    //    Cashfree payment entity shape:
    //      payment_method: { upi: {upi_id}, netbanking: {netbanking_bank_name}, card: {...} }
    //      bank_reference: the RRN-equivalent
    //      cf_payment_id
    // ─────────────────────────────────────────────────────────────────────
    @Override
    @SuppressWarnings("unchecked")
    public void enrichPaymentWithBankDetails(Payment payment, Map<String, Object> cfPaymentEntity) {
        if (cfPaymentEntity == null) return;

        Object cfPaymentId = cfPaymentEntity.get("cf_payment_id");
        if (cfPaymentId != null) payment.setCfPaymentId(String.valueOf(cfPaymentId));

        String bankRef = (String) cfPaymentEntity.get("bank_reference");
        if (bankRef != null) payment.setBankRrn(bankRef);

        Object methodRaw = cfPaymentEntity.get("payment_method");
        if (methodRaw instanceof Map<?, ?> methodMapRaw) {
            Map<String, Object> methodMap = (Map<String, Object>) methodMapRaw;
            if (!methodMap.isEmpty()) {
                String method = methodMap.keySet().iterator().next();
                payment.setPaymentMethod(method);

                Object detailsRaw = methodMap.get(method);
                if (detailsRaw instanceof Map<?, ?> detailsMapRaw) {
                    Map<String, Object> detailsMap = (Map<String, Object>) detailsMapRaw;

                    Object upiId = detailsMap.get("upi_id");
                    if (upiId != null) payment.setVpa(String.valueOf(upiId));

                    Object bankName = detailsMap.get("netbanking_bank_name");
                    if (bankName != null) payment.setBank(String.valueOf(bankName));
                }
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────
    // WEBHOOK SIGNATURE VERIFICATION — used by CashfreeWebhookController
    //   signedStr = timestamp + rawBody
    //   signature = Base64( HMAC-SHA256( clientSecret, signedStr ) )
    // Exposed here (rather than duplicated in the controller) so the same
    // clientSecret-backed logic is unit-testable and lives with the gateway
    // integration, not scattered across controllers.
    // ─────────────────────────────────────────────────────────────────────
    public boolean isWebhookSignatureValid(String timestamp, String rawBody, String receivedSignature) {
        try {
            String signedStr = timestamp + rawBody;
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(clientSecret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            byte[] hash = mac.doFinal(signedStr.getBytes(StandardCharsets.UTF_8));
            String computed = Base64.getEncoder().encodeToString(hash);
            return constantTimeEquals(computed, receivedSignature);
        } catch (Exception e) {
            return false;
        }
    }

    /** Constant-time comparison — avoids timing side-channel attacks on signature checks. */
    private boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) return false;
        byte[] aBytes = a.getBytes(StandardCharsets.UTF_8);
        byte[] bBytes = b.getBytes(StandardCharsets.UTF_8);
        if (aBytes.length != bBytes.length) return false;
        int diff = 0;
        for (int i = 0; i < aBytes.length; i++) diff |= aBytes[i] ^ bBytes[i];
        return diff == 0;
    }

    // ─────────────────────────────────────────────────────────────────────
    // HEADERS
    // ─────────────────────────────────────────────────────────────────────
    private HttpHeaders getHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("x-client-id", clientId);
        headers.set("x-client-secret", clientSecret);
        headers.set("x-api-version", API_VERSION);
        return headers;
    }

    /** Cashfree customer_id only allows alphanumerics, underscore and hyphen. */
    private String sanitizeCustomerId(String customerId) {
        return customerId == null ? "guest" : customerId.replaceAll("[^a-zA-Z0-9_-]", "");
    }
}
