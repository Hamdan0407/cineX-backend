package com.bookmyshow.service;

import com.bookmyshow.dto.*;
import com.bookmyshow.entity.*;
import com.bookmyshow.exception.PaymentFailedException;
import com.bookmyshow.repository.*;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RazorpayPaymentServiceTest {
    private final BookingRepository bookings = mock(BookingRepository.class);
    private final PaymentRepository payments = mock(PaymentRepository.class);
    private final AdminAuthService auth = mock(AdminAuthService.class);
    private final WalletService wallets = mock(WalletService.class);
    private final BookingSeatRepository seats = mock(BookingSeatRepository.class);
    private final SeatLockService holds = mock(SeatLockService.class);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final RazorpayVerificationGateway gateway = mock(RazorpayVerificationGateway.class);
    private PaymentService service;
    private Booking booking;
    private BookingSeat seat;

    @BeforeEach
    void setup() throws Exception {
        service = new PaymentService(payments, bookings, auth);
        ReflectionTestUtils.setField(service, "keySecret", "unit-test-only");
        ReflectionTestUtils.setField(service, "keyId", "rzp_test_fixture");
        ReflectionTestUtils.setField(service, "webhookSecret", "unit-test-only");
        ReflectionTestUtils.setField(service, "verificationGateway", gateway);
        lenient().when(gateway.fetchPayment("pay_1")).thenReturn(new org.json.JSONObject()
                .put("id", "pay_1").put("order_id", "order_owned").put("currency", "INR")
                .put("amount", 50000).put("status", "captured").put("captured", true));
        ReflectionTestUtils.setField(service, "walletService", wallets);
        ReflectionTestUtils.setField(service, "bookingSeatRepository", seats);
        ReflectionTestUtils.setField(service, "seatLockService", holds);
        ReflectionTestUtils.setField(service, "meterRegistry", registry);
        booking = new Booking();
        booking.setId(1L); booking.setClerkUserId("owner"); booking.setOrderId("order_owned");
        booking.setAmount(500.0); booking.setBookingStatus("PENDING_PAYMENT"); booking.setPaymentStatus("PENDING");
        Show show = new Show(); show.setId(2L); booking.setShow(show);
        Seat entity = new Seat(); entity.setId(3L);
        seat = new BookingSeat(); seat.setSeat(entity); seat.setStatus("PENDING");
        when(bookings.findByIdForUpdate(1L)).thenReturn(Optional.of(booking));
        lenient().when(seats.findByBookingId(1L)).thenReturn(List.of(seat));
        lenient().when(holds.areSeatsHeldBy(2L, List.of(3L), "owner")).thenReturn(true);
    }

    private PaymentVerifyRequest request(String order, String payment) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("unit-test-only".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = HexFormat.of().formatHex(mac.doFinal((order + "|" + payment).getBytes(StandardCharsets.UTF_8)));
        return new PaymentVerifyRequest(1L, "ignored-untrusted-user", order, payment, signature);
    }

    @Test void rejectsValidSignatureForAnotherOrderWithoutMutation() throws Exception {
        assertThrows(PaymentFailedException.class, () -> service.verifyPayment(request("order_other", "pay_1")));
        assertEquals("PENDING_PAYMENT", booking.getBookingStatus());
        verifyNoInteractions(payments, wallets);
        verify(bookings, never()).save(any());
        assertEquals(1.0, registry.get("cinex.payments.failures").tag("reason", "order_mismatch").counter().count());
    }

    @Test void invalidSignatureDoesNotPoisonPendingBooking() {
        assertThrows(PaymentFailedException.class, () -> service.verifyPayment(
                new PaymentVerifyRequest(1L, "owner", "order_owned", "pay_1", "bad")));
        assertEquals("PENDING_PAYMENT", booking.getBookingStatus());
        assertEquals("PENDING", booking.getPaymentStatus());
        verifyNoInteractions(payments);
        verify(bookings, never()).save(any());
        assertEquals(1.0, registry.get("cinex.payments.failures").tag("reason", "invalid_signature").counter().count());
    }

    @Test void validPaymentAndReplayFinalizeOnlyOnce() throws Exception {
        var request = request("order_owned", "pay_1");
        var first = service.verifyPayment(request);
        var replay = service.verifyPayment(request);
        assertEquals("SUCCESS", replay.getStatus());
        assertEquals(first.getTicketToken(), replay.getTicketToken());
        assertNotNull(replay.getTicketToken());
        verify(payments, times(1)).save(any());
        verify(bookings, times(1)).save(booking);
        verify(bookings, times(2)).findByIdForUpdate(1L);
    }

    @Test void replayStillRequiresSignatureAndCorrectOrder() throws Exception {
        service.verifyPayment(request("order_owned", "pay_1"));
        assertThrows(PaymentFailedException.class, () -> service.verifyPayment(
                new PaymentVerifyRequest(1L, "owner", "order_owned", "pay_1", null)));
        assertThrows(PaymentFailedException.class, () -> service.verifyPayment(request("other", "pay_1")));
        verify(payments, times(1)).save(any());
    }

    @ParameterizedTest @ValueSource(strings = {"CANCELLED", "FAILED", "BOOKED"})
    void terminalBookingsCannotBeFinalizedOrReopened(String state) throws Exception {
        booking.setBookingStatus(state);
        assertThrows(PaymentFailedException.class, () -> service.verifyPayment(request("order_owned", "pay_1")));
        assertThrows(PaymentFailedException.class, () -> service.payWithWallet(1L));
        assertThrows(PaymentFailedException.class, () -> service.createOrder(new CreateOrderRequest(1L, "owner")));
        assertEquals(state, booking.getBookingStatus());
        verifyNoInteractions(payments, wallets);
    }

    @Test void expiredHoldBlocksBothPaymentMethods() throws Exception {
        when(holds.areSeatsHeldBy(2L, List.of(3L), "owner")).thenReturn(false);
        assertThrows(PaymentFailedException.class, () -> service.verifyPayment(request("order_owned", "pay_1")));
        assertThrows(PaymentFailedException.class, () -> service.payWithWallet(1L));
        verifyNoInteractions(payments, wallets);
    }

    @Test void cancelledSeatCannotBeRebookedEvenWithHold() throws Exception {
        seat.setStatus("CANCELLED");
        assertThrows(PaymentFailedException.class, () -> service.verifyPayment(request("order_owned", "pay_1")));
        verifyNoInteractions(payments);
    }

    @ParameterizedTest @ValueSource(doubles = {Double.NaN, Double.POSITIVE_INFINITY, -1, 0, 0.001, 1.234, 1e20})
    void invalidAmountsNeverReachWalletOrGateway(double amount) throws Exception {
        booking.setAmount(amount);
        assertThrows(PaymentFailedException.class, () -> service.payWithWallet(1L));
        assertThrows(PaymentFailedException.class, () -> service.verifyPayment(request("order_owned", "pay_1")));
        booking.setOrderId(null);
        assertThrows(PaymentFailedException.class, () -> service.createOrder(new CreateOrderRequest(1L, "owner")));
        verifyNoInteractions(wallets, payments);
    }

    @Test void walletPaymentAndReplayDebitOnlyOnce() {
        var first = service.payWithWallet(1L);
        var second = service.payWithWallet(1L);
        assertEquals(first.getTicketToken(), second.getTicketToken());
        verify(wallets, times(1)).debitWallet(eq("owner"), eq(new java.math.BigDecimal("500.00")),
                eq(WalletReferenceType.BOOKING), eq("booking-1"), anyString());
        verify(payments, times(1)).save(any());
    }

    @Test void unauthorizedMutationsAndHistoryAreRejectedBeforeSideEffects() throws Exception {
        doThrow(new SecurityException("denied")).when(auth).validateBookingAccess(booking);
        assertThrows(SecurityException.class, () -> service.verifyPayment(request("order_owned", "pay_1")));
        assertThrows(SecurityException.class, () -> service.createOrder(new CreateOrderRequest(1L, "owner")));
        assertThrows(SecurityException.class, () -> service.payWithWallet(1L));
        assertThrows(SecurityException.class, () -> service.cancelPayment(1L, "owner"));
        doThrow(new SecurityException("denied")).when(auth).validateBookingAccess(1L);
        assertThrows(SecurityException.class, () -> service.getPaymentsByBookingId(1L));
        verifyNoInteractions(payments, wallets);
        verify(bookings, never()).save(any());
    }

    @Test void duplicateOrderCreationDoesNotContactGateway() {
        assertEquals("order_owned", service.createOrder(new CreateOrderRequest(1L, "owner")).getOrderId());
        verifyNoInteractions(payments);
    }

    @Test void cancellationCannotOverwriteSuccessfulPaymentEvenIfBookingStateIsInconsistent() {
        booking.setPaymentStatus("SUCCESS");
        service.cancelPayment(1L, "owner");
        assertEquals("SUCCESS", booking.getPaymentStatus());
        verify(bookings, never()).save(any());
    }

    @ParameterizedTest @ValueSource(strings = {"amount", "currency", "order_id", "status", "captured"})
    void rejectsProviderPaymentMismatch(String field) throws Exception {
        org.json.JSONObject payment = gateway.fetchPayment("pay_1");
        payment.put(field, field.equals("captured") ? false : field.equals("amount") ? 1 : "wrong");
        assertThrows(PaymentFailedException.class, () -> service.verifyPayment(request("order_owned", "pay_1")));
        verify(payments, never()).save(any());
        assertEquals("PENDING", booking.getPaymentStatus());
    }

    private String webhookSignature(String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("unit-test-only".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
    }

    @Test void authenticWebhookAndReplayFinalizeOnlyOnce() throws Exception {
        when(bookings.findByOrderId("order_owned")).thenReturn(Optional.of(booking));
        String body = "{\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"pay_1\",\"order_id\":\"order_owned\"}}}}";
        String signature = webhookSignature(body);
        assertThrows(PaymentFailedException.class, () -> service.acceptWebhook(body + " ", signature));
        service.acceptWebhook(body, signature);
        service.acceptWebhook(body, signature);
        verify(payments, times(1)).save(any());
        assertEquals("SUCCESS", booking.getPaymentStatus());
        String failure = "{\"event\":\"payment.failed\"}";
        service.acceptWebhook(failure, webhookSignature(failure));
        assertEquals("SUCCESS", booking.getPaymentStatus());
    }

    @Test void cancellationUsesBookingOwnerWhenReleasingSeats() {
        service.cancelPayment(1L, "untrusted-input");
        assertEquals("CANCELLED", booking.getBookingStatus());
        verify(holds).releaseSeats(2L, List.of(3L), "owner", null);
    }
}
