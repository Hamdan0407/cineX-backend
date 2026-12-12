package com.bookmyshow.service;

import com.bookmyshow.entity.Booking;
import com.bookmyshow.repository.BookingRepository;
import com.bookmyshow.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class AdminAuthServiceSecurityTest {
    private final AdminAuthService service = new AdminAuthService(mock(UserRepository.class), mock(BookingRepository.class));

    @AfterEach
    void clearContext() { SecurityContextHolder.clearContext(); }

    @Test
    void missingPrincipalCannotBecomeLocalAdminOrReadOwnerlessBooking() {
        SecurityContextHolder.clearContext();
        assertThrows(SecurityException.class, service::validateAdmin);
        assertThrows(SecurityException.class, service::getAuthenticatedClerkUserId);
        assertThrows(SecurityException.class, () -> service.validateBookingAccess(new Booking()));
    }

    @Test
    void unauthenticatedTokenCannotSupplyIdentityOrAdminPrivileges() {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.unauthenticated("admin", null));
        assertThrows(SecurityException.class, service::getAuthenticatedClerkUserId);
        assertThrows(SecurityException.class, service::validateAdmin);
    }

    @Test
    void anonymousPrincipalCannotSupplyIdentityOrAdminPrivileges() {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
                "key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
        assertThrows(SecurityException.class, service::getAuthenticatedClerkUserId);
        assertThrows(SecurityException.class, service::validateAdmin);
    }

    @Test
    void normalUserCanReadOwnBookingButCannotReadForeignOrOwnerlessBooking() {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                "owner", null, AuthorityUtils.createAuthorityList("ROLE_USER")));
        Booking booking = new Booking();
        booking.setClerkUserId("owner");
        assertDoesNotThrow(() -> service.validateBookingAccess(booking));
        assertEquals("owner", service.getAuthenticatedClerkUserId());
        booking.setClerkUserId("foreign");
        assertThrows(SecurityException.class, () -> service.validateBookingAccess(booking));
        booking.setClerkUserId(null);
        assertThrows(SecurityException.class, () -> service.validateBookingAccess(booking));
    }

    @Test
    void explicitAdminCanReadOwnerlessAndForeignBookings() {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                "admin", null, AuthorityUtils.createAuthorityList("ROLE_ADMIN")));
        assertDoesNotThrow(() -> { service.validateAdmin(); });
        assertDoesNotThrow(() -> service.validateBookingAccess(new Booking()));
        assertDoesNotThrow(() -> service.validateOwnershipOrAdmin("foreign-owner"));
    }
}
