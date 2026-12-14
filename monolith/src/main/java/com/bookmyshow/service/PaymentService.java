package com.bookmyshow.service;

import com.bookmyshow.dto.*;
import com.bookmyshow.dto.mapper.PaymentMapper;
import com.bookmyshow.entity.Booking;
import com.bookmyshow.entity.Payment;
import com.bookmyshow.entity.WalletReferenceType;
import com.bookmyshow.exception.PaymentFailedException;
import com.bookmyshow.exception.ResourceNotFoundException;
import com.bookmyshow.repository.BookingRepository;
import com.bookmyshow.repository.PaymentRepository;
import com.razorpay.Order;
import com.razorpay.RazorpayClient;
import io.micrometer.core.instrument.MeterRegistry;
import java.security.MessageDigest;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import lombok.extern.slf4j.Slf4j;

import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final BookingRepository bookingRepository;

    @Value("${razorpay.key-id:}")
    private String keyId;

    @Value("${razorpay.key-secret:}")
    private String keySecret;

    @Value("${razorpay.webhook-secret:}")
    private String webhookSecret;

    @org.springframework.beans.factory.annotation.Autowired
    private RazorpayVerificationGateway verificationGateway;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private TicketService ticketService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private EmailService emailService;

    private String getEffectiveKeyId() {
        if (keyId == null || !keyId.startsWith("rzp_test_")) {
            throw new IllegalStateException("Razorpay key ID is not configured");
        }
        return keyId;
    }

    private String getEffectiveKeySecret() {
        if (keySecret == null || keySecret.trim().isEmpty()) {
            throw new IllegalStateException("Razorpay key secret is not configured");
        }
        return keySecret;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.bookmyshow.monitoring.CineXMetricsService metricsService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private SeatLockService seatLockService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AbandonedCheckoutService abandonedCheckoutService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.bookmyshow.repository.BookingSeatRepository bookingSeatRepository;

    @org.springframework.beans.factory.annotation.Autowired
    private WalletService walletService;

    private final AdminAuthService adminAuthService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private MeterRegistry meterRegistry;

    private enum FailureReason { ORDER_MISMATCH, INVALID_STATE, INVALID_SIGNATURE, INVALID_AMOUNT, SEAT_HOLD, GATEWAY }

    private PaymentFailedException failure(FailureReason reason, String message) {
        if (meterRegistry != null) {
            meterRegistry.counter("cinex.payments.failures", "reason", reason.name().toLowerCase(java.util.Locale.ROOT)).increment();
        }
        return new PaymentFailedException(message);
    }

    public PaymentService(PaymentRepository paymentRepository, BookingRepository bookingRepository,
                          AdminAuthService adminAuthService) {
        this.paymentRepository = paymentRepository;
        this.bookingRepository = bookingRepository;
        this.adminAuthService = adminAuthService;
    }

    /**
     * Step 1: Create Razorpay Order
     * Calculates amount only on backend, never trusts frontend amount.
     */
    @org.springframework.transaction.annotation.Transactional
    public OrderResponse createOrder(CreateOrderRequest request) {
        Booking booking = bookingRepository.findByIdForUpdate(request.getBookingId())
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found with ID: " + request.getBookingId()));

        adminAuthService.validateBookingAccess(booking);

        requirePending(booking);
        requireSeatHold(booking);
        if (booking.getOrderId() != null && !booking.getOrderId().isBlank()) {
            BigDecimal existing = bookingAmount(booking);
            return new OrderResponse(booking.getOrderId(), booking.getId(), existing.movePointRight(2).longValueExact(),
                    existing.doubleValue(), "INR", getEffectiveKeyId(), "CineX", "Movie Ticket", booking.getMovieTitle(), null);
        }
        BigDecimal amount = bookingAmount(booking);
        Double bookingAmount = amount.doubleValue();
        long amountInPaise = amount.movePointRight(2).longValueExact();
        String effectiveKeyId = getEffectiveKeyId();
        String effectiveKeySecret = getEffectiveKeySecret();
        String orderId;

        try {
            RazorpayClient razorpayClient = new RazorpayClient(effectiveKeyId, effectiveKeySecret);
            JSONObject orderRequest = new JSONObject();
            orderRequest.put("amount", amountInPaise);
            orderRequest.put("currency", "INR");
            orderRequest.put("receipt", "txn_" + booking.getId());

            Order order = razorpayClient.orders.create(orderRequest);
            orderId = order.get("id");
            log.info("Created Razorpay Test Order {} for Booking ID {}", orderId, booking.getId());
        } catch (Exception e) {
            log.error("Razorpay order creation failed for booking {} ({})", booking.getId(), e.getClass().getSimpleName());
            throw failure(FailureReason.GATEWAY, "Unable to create Razorpay order. Please try again.");
        }

        // Store Order ID and update status to PENDING_PAYMENT
        booking.setOrderId(orderId);
        booking.setPaymentStatus("PENDING");
        booking.setBookingStatus("PENDING_PAYMENT");
        bookingRepository.save(booking);

        Payment payment = new Payment();
        payment.setBookingId(booking.getId());
        payment.setAmount(bookingAmount);
        payment.setStatus("PENDING");
        payment.setOrderId(orderId);
        paymentRepository.save(payment);

        if (abandonedCheckoutService != null) {
            abandonedCheckoutService.markPaymentPending(booking.getId(), orderId);
        }

        if (metricsService != null) {
            metricsService.recordBookingAttempt();
        }

        return new OrderResponse(
                orderId,
                booking.getId(),
                amountInPaise,
                bookingAmount,
                "INR",
                effectiveKeyId,
                "CineX",
                "Movie Ticket - " + (booking.getMovieTitle() != null ? booking.getMovieTitle() : "Cinema"),
                booking.getMovieTitle(),
                null
        );
    }

    /**
     * Step 3: Verify Razorpay Signature using HMAC SHA256
     * Never trusts payment success from frontend.
     */
    @org.springframework.transaction.annotation.Transactional
    public PaymentResponse verifyPayment(PaymentVerifyRequest request) {
        Booking booking = bookingRepository.findByIdForUpdate(request.getBookingId())
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found with ID: " + request.getBookingId()));

        adminAuthService.validateBookingAccess(booking);

        if (request.getRazorpayOrderId() == null || request.getRazorpayOrderId().isBlank()
                || !request.getRazorpayOrderId().equals(booking.getOrderId())
                || request.getRazorpayPaymentId() == null || request.getRazorpayPaymentId().isBlank()
                || "WALLET".equals(request.getRazorpayPaymentId())) {
            throw failure(FailureReason.ORDER_MISMATCH, "Payment does not match the booking order");
        }
        String payload = booking.getOrderId() + "|" + request.getRazorpayPaymentId();
        if (!verifyHmacSha256(payload, request.getRazorpaySignature(), getEffectiveKeySecret())) {
            // Untrusted callbacks must not mutate a legitimate checkout.
            throw failure(FailureReason.INVALID_SIGNATURE, "Payment verification failed: Invalid Razorpay HMAC SHA256 signature");
        }
        if ("BOOKED".equals(booking.getBookingStatus()) && "SUCCESS".equals(booking.getPaymentStatus())
                && request.getRazorpayPaymentId().equals(booking.getPaymentId())) {
            PaymentResponse replay = new PaymentResponse("SUCCESS", booking.getPaymentId(),
                    booking.getOrderId(), booking.getId(), "Payment already verified");
            replay.setTicketToken(booking.getTicketToken());
            return replay;
        }
        requirePending(booking);
        bookingAmount(booking);
        requireSeatHold(booking);

        verifyCapturedPayment(booking, request.getRazorpayPaymentId());
        log.info("Payment successfully verified for Booking {} with Payment ID {}", booking.getId(), request.getRazorpayPaymentId());
        return finalizeSuccessfulPayment(booking, request.getRazorpayPaymentId(), request.getRazorpayOrderId(), request.getRazorpaySignature(), "Payment verified successfully");
    }

    private void verifyCapturedPayment(Booking booking, String paymentId) {
        JSONObject payment;
        try {
            payment = verificationGateway.fetchPayment(paymentId);
        } catch (RuntimeException ex) {
            throw failure(FailureReason.GATEWAY, "Payment verification is temporarily unavailable");
        }
        if (!paymentId.equals(payment.optString("id"))
                || !booking.getOrderId().equals(payment.optString("order_id"))
                || !"INR".equals(payment.optString("currency"))
                || !"captured".equals(payment.optString("status"))
                || !payment.optBoolean("captured", false)
                || bookingAmount(booking).movePointRight(2).compareTo(payment.optBigDecimal("amount", BigDecimal.valueOf(-1))) != 0) {
            throw failure(FailureReason.INVALID_AMOUNT, "Payment amount, currency or capture status does not match the booking");
        }
    }

    @org.springframework.transaction.annotation.Transactional
    public void acceptWebhook(String rawBody, String signature) {
        if (webhookSecret == null || webhookSecret.isBlank()
                || !verifyHmacSha256(rawBody, signature, webhookSecret)) {
            throw failure(FailureReason.INVALID_SIGNATURE, "Invalid webhook signature");
        }
        JSONObject event = new JSONObject(rawBody);
        if (!"payment.captured".equals(event.optString("event"))) return;
        JSONObject payment = event.getJSONObject("payload").getJSONObject("payment").getJSONObject("entity");
        Booking candidate = bookingRepository.findByOrderId(payment.getString("order_id"))
                .orElseThrow(() -> new ResourceNotFoundException("Payment order not found"));
        Booking booking = bookingRepository.findByIdForUpdate(candidate.getId()).orElseThrow();
        String paymentId = payment.getString("id");
        if ("SUCCESS".equals(booking.getPaymentStatus()) && paymentId.equals(booking.getPaymentId())) return;
        requirePending(booking);
        requireSeatHold(booking);
        verifyCapturedPayment(booking, paymentId);
        finalizeSuccessfulPayment(booking, paymentId, booking.getOrderId(), null, "Payment reconciled");
    }

    /** Wallet checkout is atomic: validate held seats, debit the verified owner's wallet, then finalize normally. */
    @org.springframework.transaction.annotation.Transactional
    public PaymentResponse payWithWallet(Long bookingId) {
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found with ID: " + bookingId));
        adminAuthService.validateBookingAccess(booking);

        if ("BOOKED".equals(booking.getBookingStatus()) && "SUCCESS".equals(booking.getPaymentStatus()) && "WALLET".equals(booking.getPaymentId())) {
            PaymentResponse replay = new PaymentResponse("SUCCESS", "WALLET", null, booking.getId(), "Wallet payment already completed");
            replay.setTicketToken(booking.getTicketToken());
            return replay;
        }
        requirePending(booking);
        requireSeatHold(booking);
        BigDecimal total = bookingAmount(booking);

        walletService.debitWallet(booking.getClerkUserId(), total, WalletReferenceType.BOOKING,
                "booking-" + booking.getId(), "Movie Booking - Booking #" + booking.getId());
        return finalizeSuccessfulPayment(booking, "WALLET", null, null, "Wallet payment completed successfully");
    }

    private PaymentResponse finalizeSuccessfulPayment(Booking booking, String transactionId, String orderId, String signature, String message) {
        booking.setPaymentStatus("SUCCESS");
        booking.setBookingStatus("BOOKED");
        booking.setPaymentId(transactionId);
        booking.setSignature(signature);
        if (booking.getTicketToken() == null) booking.setTicketToken(UUID.randomUUID().toString());
        bookingRepository.save(booking);

        Payment payment = new Payment();
        payment.setBookingId(booking.getId());
        payment.setAmount(booking.getAmount() != null ? booking.getAmount() : booking.getTotalAmount());
        payment.setStatus("SUCCESS");
        payment.setOrderId(orderId);
        payment.setTransactionId(transactionId);
        payment.setSignature(signature);
        paymentRepository.save(payment);

        if (abandonedCheckoutService != null) {
            abandonedCheckoutService.markCompleted(booking.getId());
        }

        if (metricsService != null) {
            afterCommit(() -> {
                metricsService.recordSuccessfulBooking(java.math.BigDecimal.valueOf(payment.getAmount()));
                metricsService.recordTicketGenerated();
            });
        }

        if (bookingSeatRepository != null) {
            java.util.List<com.bookmyshow.entity.BookingSeat> bookingSeats = bookingSeatRepository.findByBookingId(booking.getId());
            if (bookingSeats != null && !bookingSeats.isEmpty()) {
                bookingSeats.forEach(bs -> bs.setStatus("BOOKED"));
                bookingSeatRepository.saveAll(bookingSeats);
                if (seatLockService != null && booking.getShow() != null) {
                    java.util.List<Long> sIds = bookingSeats.stream().map(bs -> bs.getSeat().getId()).collect(java.util.stream.Collectors.toList());
                    afterCommit(() -> seatLockService.broadcastSeatBooked(booking.getShow().getId(), sIds, booking.getClerkUserId() != null ? booking.getClerkUserId() : "VERIFIED_USER"));
                }
            }
        }

        if (booking.getUserEmail() != null && !booking.getUserEmail().trim().isEmpty() && ticketService != null && emailService != null) {
            afterCommit(() -> {
            try {
                String qrBase64 = ticketService.generateQrCodeBase64(booking.getTicketToken());
                emailService.sendHtmlTicketConfirmation(booking.getUserEmail(), booking, qrBase64, booking.getTicketToken());
            } catch (Exception e) {
                log.error("Failed to send HTML ticket email ({})", e.getClass().getSimpleName());
            }
            });
        }

        PaymentResponse response = new PaymentResponse("SUCCESS", transactionId, orderId, booking.getId(), message);
        response.setTicketToken(booking.getTicketToken());
        return response;
    }

    private void afterCommit(Runnable action) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                new org.springframework.transaction.support.TransactionSynchronization() {
                    @Override public void afterCommit() {
                        try { action.run(); }
                        catch (RuntimeException ex) { log.warn("Post-payment notification failed ({})", ex.getClass().getSimpleName()); }
                    }
                });
        } else {
            action.run();
        }
    }

    /**
     * Handle payment cancellation or timeout
     */
    @org.springframework.transaction.annotation.Transactional
    public void cancelPayment(Long bookingId, String authenticatedClerkUserId) {
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found with ID: " + bookingId));

        adminAuthService.validateBookingAccess(booking);

        if (!"BOOKED".equals(booking.getBookingStatus()) && !"SUCCESS".equals(booking.getPaymentStatus())) {
            log.info("Cancelling payment/booking for ID {}", bookingId);
            booking.setPaymentStatus("FAILED");
            booking.setBookingStatus("CANCELLED");
            bookingRepository.save(booking);

            if (bookingSeatRepository != null) {
                java.util.List<com.bookmyshow.entity.BookingSeat> bookingSeats = bookingSeatRepository.findByBookingId(bookingId);
                if (bookingSeats != null && !bookingSeats.isEmpty()) {
                    bookingSeats.forEach(bs -> {
                        if (!"BOOKED".equals(bs.getStatus())) {
                            bs.setStatus("CANCELLED");
                        }
                    });
                    bookingSeatRepository.saveAll(bookingSeats);
                    if (seatLockService != null && booking.getShow() != null) {
                        java.util.List<Long> seatIds = bookingSeats.stream()
                                .map(bs -> bs.getSeat().getId())
                                .collect(java.util.stream.Collectors.toList());
                        // The booking has already passed ownership/admin authorization above. Release the
                        // associated hold only if it still belongs to the booking owner.
                        seatLockService.releaseSeats(booking.getShow().getId(), seatIds, booking.getClerkUserId(), null);
                    }
                }
            }

            if (abandonedCheckoutService != null) {
                abandonedCheckoutService.markPaymentCancelled(bookingId);
            }
        }
    }

    private void requirePending(Booking booking) {
        if (!"PENDING_PAYMENT".equals(booking.getBookingStatus()) || !"PENDING".equals(booking.getPaymentStatus())) {
            throw failure(FailureReason.INVALID_STATE, "This booking is no longer available for payment");
        }
    }

    private BigDecimal bookingAmount(Booking booking) {
        Double value = booking.getAmount() != null ? booking.getAmount() : booking.getTotalAmount();
        if (value == null || !Double.isFinite(value) || value <= 0) {
            throw failure(FailureReason.INVALID_AMOUNT, "Invalid booking total");
        }
        try {
            BigDecimal amount = BigDecimal.valueOf(value).setScale(2, java.math.RoundingMode.UNNECESSARY);
            amount.movePointRight(2).longValueExact();
            return amount;
        } catch (ArithmeticException ex) {
            throw failure(FailureReason.INVALID_AMOUNT, "Invalid booking total");
        }
    }

    private void requireSeatHold(Booking booking) {
        if (booking.getShow() == null || bookingSeatRepository == null || seatLockService == null
                || booking.getClerkUserId() == null || booking.getClerkUserId().isBlank()) {
            throw failure(FailureReason.SEAT_HOLD, "Unable to verify the seat hold for this booking");
        }
        var seats = bookingSeatRepository.findByBookingId(booking.getId());
        if (seats == null || seats.isEmpty() || seats.stream().anyMatch(bs -> bs.getSeat() == null
                || bs.getSeat().getId() == null || !"PENDING".equals(bs.getStatus()))) {
            throw failure(FailureReason.SEAT_HOLD, "Your seat hold has expired. Please select your seats again.");
        }
        var ids = seats.stream().map(bs -> bs.getSeat().getId()).toList();
        if (!seatLockService.areSeatsHeldBy(booking.getShow().getId(), ids, booking.getClerkUserId())) {
            throw failure(FailureReason.SEAT_HOLD, "Your seat hold has expired. Please select your seats again.");
        }
    }

    private boolean verifyHmacSha256(String payload, String expectedSignature, String secret) {
        if (expectedSignature == null || !expectedSignature.matches("[0-9a-f]{64}")) return false;
        try {
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            javax.crypto.spec.SecretKeySpec secretKeySpec = new javax.crypto.spec.SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
            mac.init(secretKeySpec);
            byte[] hash = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            StringBuilder hexString = new StringBuilder();
            for (byte b : hash) {
                String hex = Integer.toHexString(0xff & b);
                if (hex.length() == 1) hexString.append('0');
                hexString.append(hex);
            }
            return MessageDigest.isEqual(hexString.toString().getBytes(StandardCharsets.US_ASCII),
                    expectedSignature.getBytes(StandardCharsets.US_ASCII));
        } catch (Exception e) {
            log.error("Error computing HMAC SHA256 ({})", e.getClass().getSimpleName());
            return false;
        }
    }


    public List<PaymentDto> getPaymentsByBookingId(Long bookingId) {
        adminAuthService.validateBookingAccess(bookingId);
        return paymentRepository.findByBookingId(bookingId).stream()
                .map(PaymentMapper::toResponse)
                .collect(Collectors.toList());
    }
}
