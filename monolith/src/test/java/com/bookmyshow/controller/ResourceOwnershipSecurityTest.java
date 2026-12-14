package com.bookmyshow.controller;

import com.bookmyshow.entity.Booking;
import com.bookmyshow.entity.User;
import com.bookmyshow.entity.WalletReferenceType;
import com.bookmyshow.repository.BookingRepository;
import com.bookmyshow.repository.UserRepository;
import com.bookmyshow.service.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ResourceOwnershipSecurityTest {
    @Autowired private MockMvc mvc;
    @Autowired private BookingRepository bookings;
    @Autowired private UserRepository users;
    @Autowired private WalletService wallets;
    private Booking booking;

    @BeforeEach
    void setUp() {
        booking = new Booking();
        booking.setClerkUserId("ticket-owner");
        booking.setMovieTitle("Ownership test");
        booking.setTheatreName("Test cinema");
        booking.setShowDate("2026-12-20");
        booking.setShowTime("18:00");
        booking.setSeatIds("A1");
        booking.setAmount(250.0);
        booking.setTotalAmount(250.0);
        booking.setBookingStatus("BOOKED");
        booking.setPaymentStatus("SUCCESS");
        booking.setTicketToken("ownership-" + UUID.randomUUID());
        booking = bookings.save(booking);
    }

    private String ticketPath(String endpoint) {
        return "/api/tickets/" + endpoint + "/" + ("download-by-booking".equals(endpoint) ? booking.getId() : booking.getTicketToken());
    }

    @ParameterizedTest
    @ValueSource(strings = {"verify", "qr", "download", "download-by-booking"})
    void foreignUserCannotReadAnyTicketRepresentation(String endpoint) throws Exception {
        mvc.perform(get(ticketPath(endpoint)).with(user("attacker")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
    }

    @ParameterizedTest
    @ValueSource(strings = {"verify", "qr", "download", "download-by-booking"})
    void unauthenticatedTicketAccessIsRejected(String endpoint) throws Exception {
        mvc.perform(get(ticketPath(endpoint))).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @ValueSource(strings = {"verify", "qr", "download", "download-by-booking"})
    void ticketOwnerCanReadEveryRepresentation(String endpoint) throws Exception {
        mvc.perform(get(ticketPath(endpoint)).with(user("ticket-owner"))).andExpect(status().isOk());
    }

    @Test
    void adminCanVerifyForeignTicket() throws Exception {
        mvc.perform(get(ticketPath("verify")).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.bookingId").value(booking.getId()));
    }

    @Test
    void deniedCancellationDoesNotMutateBooking() throws Exception {
        mvc.perform(delete("/api/bookings/{id}", booking.getId()).with(user("attacker")))
                .andExpect(status().isForbidden());
        assertEquals("BOOKED", bookings.findById(booking.getId()).orElseThrow().getBookingStatus());
    }

    @Test
    void normalUserCannotListSearchOrChangeBookingStatus() throws Exception {
        for (String path : new String[]{"/api/bookings", "/api/bookings/search", "/api/bookings/paginated", "/api/bookings/search/paginated?query=owner"}) {
            mvc.perform(get(path).with(user("ticket-owner"))).andExpect(status().isForbidden());
        }
        mvc.perform(put("/api/bookings/{id}/status", booking.getId()).param("bookingStatus", "CANCELLED")
                        .with(user("ticket-owner"))).andExpect(status().isForbidden());
        assertEquals("BOOKED", bookings.findById(booking.getId()).orElseThrow().getBookingStatus());
    }

    @Test
    void ownerlessBookingsRemainAdminOnly() throws Exception {
        booking.setClerkUserId(null);
        bookings.saveAndFlush(booking);
        mvc.perform(get("/api/bookings/{id}", booking.getId()).with(user("ticket-owner"))).andExpect(status().isForbidden());
        mvc.perform(get(ticketPath("verify")).with(user("ticket-owner"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/bookings/{id}", booking.getId()).with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
    }

    @Test
    void numericUserHistoryCannotExposeAnotherAccountsBookings() throws Exception {
        User target = new User();
        target.setClerkUserId("ticket-owner");
        target.setEmail("ownership-" + UUID.randomUUID() + "@example.com");
        target = users.save(target);
        mvc.perform(get("/api/bookings/user/{id}", target.getId()).with(user("attacker"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/bookings/user/{id}", target.getId()).with(user("ticket-owner"))).andExpect(status().isOk());
    }

    @Test
    void walletAndTransactionsUsePrincipalDespiteSpoofedQueryAndHeaders() throws Exception {
        String owner = "wallet-owner-" + UUID.randomUUID();
        String foreign = "wallet-foreign-" + UUID.randomUUID();
        wallets.creditWallet(owner, new BigDecimal("17.00"), WalletReferenceType.PROMOTION, "own-reference", "own-credit");
        wallets.creditWallet(foreign, new BigDecimal("91.00"), WalletReferenceType.PROMOTION, "foreign-reference", "foreign-credit");
        mvc.perform(get("/api/wallet").with(user(owner)).param("clerkUserId", foreign).header("X-User-Id", foreign))
                .andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(17.0));
        mvc.perform(get("/api/wallet/transactions").with(user(owner)).param("clerkUserId", foreign).header("X-User-Id", foreign))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].referenceId").value("own-reference"));
        mvc.perform(get("/api/wallet/transactions")).andExpect(status().isUnauthorized());
    }
}
