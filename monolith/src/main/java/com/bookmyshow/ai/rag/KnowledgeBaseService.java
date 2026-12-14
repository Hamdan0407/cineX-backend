package com.bookmyshow.ai.rag;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

@Service
public class KnowledgeBaseService {

    private static final List<PolicyDoc> POLICY_DOCS = List.of(
            new PolicyDoc("cancellation",
                    "Tickets on CineX can be cancelled up to 2 hours before showtime for a 75% refund to your original payment method or CineX Wallet."),
            new PolicyDoc("refund",
                    "Refunds for cancelled bookings are processed within 5-7 business days to your Razorpay payment source, or instantly to CineX Wallet."),
            new PolicyDoc("seat_lock",
                    "Selected seats are held in Redis for 10 minutes during checkout. If payment is not completed in time, seats are automatically released.")
    );

    public String retrieveRelevantContext(String query) {
        if (query == null || query.isBlank()) {
            return "";
        }
        String lower = query.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        for (PolicyDoc doc : POLICY_DOCS) {
            if (lower.contains(doc.topic())
                    || (doc.topic().equals("cancellation") && lower.contains("cancel"))
                    || (doc.topic().equals("seat_lock") && (lower.contains("hold") || lower.contains("lock")))) {
                sb.append(doc.content()).append("\n");
            }
        }
        return sb.toString().trim();
    }

    private record PolicyDoc(String topic, String content) {
    }
}
