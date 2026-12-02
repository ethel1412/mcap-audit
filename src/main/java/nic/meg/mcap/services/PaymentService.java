package nic.meg.mcap.services;

import java.util.Map;

import nic.meg.mcap.entities.Payment;

public interface PaymentService {

    Map<String, String> createOrder(Double amount, String customerId, String customerName,
                                    String customerEmail, String customerPhone,
                                    String returnUrl, String orderId);

    /**
     * Fetches the gateway's order-level status.
     * Active impl (Cashfree): order_status — ACTIVE / PAID / EXPIRED / TERMINATED.
     * Disabled impl (Razorpay, see RazorpayPaymentServiceImpl): created / attempted / paid.
     */
    Map<String, Object> fetchPaymentStatus(String orderId);

    /**
     * Fetches gateway payment-level details for the given order.
     * Active impl (Cashfree): looks up by our orderId (== Cashfree order_id) and
     * returns the most recent successful attempt — method, vpa/bank, bank_reference, etc.
     * Disabled impl (Razorpay): looked up by a pay_XXXXXXXX payment ID instead.
     */
    Map<String, Object> fetchPaymentDetails(String orderId);

    /**
     * Client-side signature verification. Only meaningful for gateways (Razorpay) that
     * return a signed payload to the browser after checkout. Cashfree's Drop-in Checkout
     * does not — the active implementation always returns false here; trust instead
     * comes from re-querying fetchPaymentStatus()/fetchPaymentDetails() server-to-server.
     */
    boolean verifyPaymentSignature(String orderId, String paymentId, String signature);

    void updatePaymentStatus(String orderId, String status);

    /**
     * Persists the gateway's payment ID (and signature, where the gateway provides one)
     * onto the Payment record after a successful payment is confirmed, then enriches
     * with bank-level details (RRN, UPI transaction ID, VPA, bank, payment method).
     */
    void finalizePaymentRecord(String orderId, String paymentId, String signature);

    /**
     * Extracts and saves bank-level fields (method, vpa, bank, reference id) from a
     * gateway payment entity map onto the given Payment object.
     * Does NOT call save() — caller is responsible for persisting.
     */
    void enrichPaymentWithBankDetails(Payment payment, Map<String, Object> gatewayPaymentEntity);
}
