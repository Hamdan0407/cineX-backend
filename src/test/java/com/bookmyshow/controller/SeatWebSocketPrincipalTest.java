package com.bookmyshow.controller;

import com.bookmyshow.dto.SeatSelectRequestDto;
import com.bookmyshow.service.SeatLockService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SeatWebSocketPrincipalTest {
    private SeatLockService locks;
    private SeatWebSocketController controller;
    private SeatSelectRequestDto request;
    private SimpMessageHeaderAccessor headers;
    private final Authentication stompUser = UsernamePasswordAuthenticationToken.authenticated(
            "stomp-owner", null, AuthorityUtils.createAuthorityList("ROLE_USER"));

    @BeforeEach
    void setUp() {
        locks = mock(SeatLockService.class);
        controller = new SeatWebSocketController();
        ReflectionTestUtils.setField(controller, "seatLockService", locks);
        request = SeatSelectRequestDto.builder().showId(501L).seatIds(List.of(99L)).userId("spoofed-body-owner").action("SELECT").build();
        headers = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        headers.setSessionId("stomp-session");
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void clearContext() { SecurityContextHolder.clearContext(); }

    @Test
    void stompUsesMessagePrincipalWithEmptyHttpThreadContext() {
        controller.handleSeatSelection(request, headers, stompUser);
        verify(locks).holdSeats(501L, List.of(99L), "stomp-owner", "stomp-session");
    }

    @Test
    void stompIgnoresDifferentHttpThreadPrincipalAndBodyIdentityOnRelease() {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                "unrelated-http-user", null, AuthorityUtils.createAuthorityList("ROLE_ADMIN")));
        request.setAction("DESELECT");
        controller.handleSeatSelection(request, headers, stompUser);
        verify(locks).releaseSeats(501L, List.of(99L), "stomp-owner", "stomp-session");
    }

    @Test
    void noMessagePrincipalCannotFallBackToBodyOrHttpContext() {
        SecurityContextHolder.getContext().setAuthentication(stompUser);
        assertThrows(AccessDeniedException.class, () -> controller.handleSeatSelection(request, headers, null));
        assertThrows(AccessDeniedException.class, () -> controller.handleSeatSelection(request, headers,
                UsernamePasswordAuthenticationToken.unauthenticated("body-user", null)));
        verifyNoInteractions(locks);
    }
}
