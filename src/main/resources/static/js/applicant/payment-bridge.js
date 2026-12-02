document.addEventListener("DOMContentLoaded", function () {
    const payBtn = document.getElementById("payCfBtn");
    if (!payBtn) return;

    const orderId   = payBtn.getAttribute("data-order-id");
    const sessionId = payBtn.getAttribute("data-session-id");

    // Guard: abort early if required params are missing
    if (!orderId   || orderId   === "null" ||
        !sessionId || sessionId === "null") {
        console.error("[payment-bridge] Missing Cashfree order ID or session ID.");
        alert("Payment session could not be initialised. Please try again.");
        return;
    }

    if (typeof window.Cashfree !== "function") {
        console.error("[payment-bridge] Cashfree SDK not loaded.");
        alert("Payment Gateway failed to load. Please check your internet connection and try again.");
        return;
    }

    // NOTE: set to "production" once live keys/domain are configured with Cashfree.
    const cashfree = Cashfree({ mode: "sandbox" });

    function openCheckout() {
        try {
            cashfree.checkout({
                paymentSessionId: sessionId,
                // Full-page redirect flow: Cashfree itself navigates the browser to our
                // return_url (configured server-side when the order was created) once the
                // payment completes or the user backs out. We don't handle a client-side
                // "success" callback here — the server re-verifies the order status against
                // Cashfree's API before treating anything as paid, so nothing sensitive
                // depends on this redirect happening cleanly.
                redirectTarget: "_self"
            }).catch(function (err) {
                console.error("[payment-bridge] Error opening Cashfree checkout:", err);
                alert("Could not open the payment window. Please try again.");
            });
        } catch (e) {
            console.error("[payment-bridge] Error opening Cashfree checkout:", e);
            alert("Could not open the payment window. Please try again.");
        }
    }

    // Wire fallback button
    payBtn.addEventListener("click", openCheckout);

    // Auto-open after a short delay, then show the fallback button
    setTimeout(function () {
        openCheckout();
        payBtn.classList.remove("d-none"); // Fallback visible if checkout fails to appear
    }, 500);
});
