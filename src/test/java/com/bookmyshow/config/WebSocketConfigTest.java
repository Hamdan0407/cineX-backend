package com.bookmyshow.config;

import com.bookmyshow.filter.ClerkJwtAuthenticationFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.StompWebSocketEndpointRegistration;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WebSocketConfigTest {
    private ClerkJwtAuthenticationFilter jwt;
    private WebSocketConfig config;
    private ChannelInterceptor interceptor;
    private final Authentication user = UsernamePasswordAuthenticationToken.authenticated(
            "verified-user", null, AuthorityUtils.createAuthorityList("ROLE_USER"));

    static class Registration extends ChannelRegistration {
        ChannelInterceptor interceptor() { return getInterceptors().get(0); }
    }

    @BeforeEach
    void setUp() {
        jwt = mock(ClerkJwtAuthenticationFilter.class);
        config = new WebSocketConfig(jwt, List.of("https://cinextickets.in"));
        Registration registration = new Registration();
        config.configureClientInboundChannel(registration);
        interceptor = registration.interceptor();
    }

    private Message<byte[]> frame(StompCommand command, String destination, java.security.Principal principal) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        accessor.setSessionId("seat-session");
        accessor.setDestination(destination);
        accessor.setUser(principal);
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    @Test
    void connectPersistsVerifiedPrincipalThroughOriginalAccessorCallback() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.setNativeHeader("Authorization", "Bearer signed-token");
        accessor.setLeaveMutable(true);
        AtomicReference<java.security.Principal> sessionUser = new AtomicReference<>();
        accessor.setUserChangeCallback(sessionUser::set);
        when(jwt.authenticate("signed-token")).thenReturn(user);
        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        assertSame(message, interceptor.preSend(message, null));
        assertSame(user, accessor.getUser());
        assertSame(user, sessionUser.get());
        assertNotNull(interceptor.preSend(frame(StompCommand.SUBSCRIBE, "/topic/shows/501/seats", sessionUser.get()), null));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"Bearer ", "Basic token"})
    void connectRequiresBearerCredentialsEvenWhenHandshakeHasPrincipal(String authorization) {
        Message<byte[]> message = frame(StompCommand.CONNECT, null, user);
        StompHeaderAccessor accessor = org.springframework.messaging.support.MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (authorization != null) accessor.setNativeHeader("Authorization", authorization);
        assertThrows(AccessDeniedException.class, () -> interceptor.preSend(message, null));
        verifyNoInteractions(jwt);
    }

    @Test
    void connectRejectsInvalidToken() {
        Message<byte[]> message = frame(StompCommand.CONNECT, null, null);
        StompHeaderAccessor accessor = org.springframework.messaging.support.MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        accessor.setNativeHeader("Authorization", "Bearer invalid-token");
        when(jwt.authenticate("invalid-token")).thenThrow(new org.springframework.security.authentication.BadCredentialsException("Invalid"));
        assertThrows(org.springframework.security.authentication.BadCredentialsException.class, () -> interceptor.preSend(message, null));
        assertNull(accessor.getUser());
    }

    @Test
    void authenticatedUserCanSendSeatCommands() {
        assertNotNull(interceptor.preSend(frame(StompCommand.SEND, "/app/shows/select-seat", user), null));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"/topic/shows/501/seats", "/queue/private", "/app/admin", "/app/shows/select-seat/", "/app/shows/select-seat/other"})
    void sendCannotPublishToBrokerOrOtherApplicationDestinations(String destination) {
        assertThrows(AccessDeniedException.class, () -> interceptor.preSend(frame(StompCommand.SEND, destination, user), null));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"/topic/**", "/topic/shows/*/seats", "/topic/shows/501/**", "/queue/private", "/user/queue/private", "/app/shows/select-seat", "/topic/shows/0/seats", "/topic/shows/-1/seats", "/topic/shows/501/seats/other"})
    void subscriptionIsLimitedToOneConcreteShowTopic(String destination) {
        assertThrows(AccessDeniedException.class, () -> interceptor.preSend(frame(StompCommand.SUBSCRIBE, destination, user), null));
    }

    @Test
    void sendAndSubscribeRequireVerifiedAuthenticatedRole() {
        List<java.security.Principal> invalid = java.util.Arrays.asList(null,
                (java.security.Principal) () -> "unverified-user",
                UsernamePasswordAuthenticationToken.unauthenticated("user", null),
                new AnonymousAuthenticationToken("key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_USER")),
                UsernamePasswordAuthenticationToken.authenticated("user", null, AuthorityUtils.createAuthorityList("ROLE_AUDITOR")));
        for (java.security.Principal principal : invalid) {
            assertThrows(AccessDeniedException.class, () -> interceptor.preSend(frame(StompCommand.SEND, "/app/shows/select-seat", principal), null));
            assertThrows(AccessDeniedException.class, () -> interceptor.preSend(frame(StompCommand.SUBSCRIBE, "/topic/shows/501/seats", principal), null));
        }
    }

    @Test
    void adminCanSubscribeAndDisconnectRemainsAvailableForCleanup() {
        Authentication admin = UsernamePasswordAuthenticationToken.authenticated("admin", null, AuthorityUtils.createAuthorityList("ROLE_ADMIN"));
        assertNotNull(interceptor.preSend(frame(StompCommand.SUBSCRIBE, "/topic/shows/501/seats", admin), null));
        assertNotNull(interceptor.preSend(frame(StompCommand.DISCONNECT, null, null), null));
    }

    @Test
    void nativeAndSockJsEndpointsUseExactOrigins() {
        StompEndpointRegistry registry = mock(StompEndpointRegistry.class);
        StompWebSocketEndpointRegistration endpoint = mock(StompWebSocketEndpointRegistration.class, RETURNS_SELF);
        when(registry.addEndpoint("/ws/seats")).thenReturn(endpoint);
        config.registerStompEndpoints(registry);
        verify(endpoint, times(2)).setAllowedOrigins("https://cinextickets.in");
        verify(endpoint, never()).setAllowedOriginPatterns(any(String[].class));
        verify(endpoint).withSockJS();
    }
}
