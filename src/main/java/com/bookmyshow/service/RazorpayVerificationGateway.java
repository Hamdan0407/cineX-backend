package com.bookmyshow.service;

import com.razorpay.RazorpayClient;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Server-to-server verification. This gateway never captures or retries a payment. */
@Component
public class RazorpayVerificationGateway {
    @Value("${razorpay.key-id:}") private String keyId;
    @Value("${razorpay.key-secret:}") private String secret;

    public JSONObject fetchPayment(String paymentId) {
        if (keyId == null || !keyId.startsWith("rzp_test_") || secret == null || secret.isBlank()) {
            throw new IllegalStateException("Razorpay test credentials are required");
        }
        try {
            return new RazorpayClient(keyId, secret).payments.fetch(paymentId).toJson();
        } catch (Exception ex) {
            throw new IllegalStateException("Payment provider verification unavailable");
        }
    }
}
