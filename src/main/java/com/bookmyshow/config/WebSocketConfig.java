package com.bookmyshow.config;

import com.bookmyshow.filter.ClerkJwtAuthenticationFilter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

import java.util.List;

/** Authenticates STOMP sessions and restricts clients to the live-seat protocol. */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {
    private final ClerkJwtAuthenticationFilter jwtAuthenticationFilter;
    private final List<String> allowedOrigins;

    public WebSocketConfig(ClerkJwtAuthenticationFilter jwtAuthenticationFilter,
                           @Qualifier("allowedWebOrigins") List<String> allowedOrigins) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
        this.allowedOrigins = allowedOrigins;
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.setApplicationDestinationPrefixes("/app");
        registry.enableSimpleBroker("/topic");
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                // Mutate the original accessor: Spring's CONNECT callback persists this principal
                // for later frames. Wrapping a copy loses both the callback and the authenticated user.
                StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
                if (accessor == null) {
                    throw new AccessDeniedException("STOMP headers are required");
                }
                StompCommand command = accessor.getCommand();
                if (command == StompCommand.CONNECT || command == StompCommand.STOMP) {
                    String authorization = accessor.getFirstNativeHeader("Authorization");
                    if (authorization == null || !authorization.startsWith("Bearer ")
                            || authorization.substring(7).isBlank()) {
                        throw new AccessDeniedException("Clerk authentication is required for live seat updates");
                    }
                    Authentication authentication = jwtAuthenticationFilter.authenticate(authorization.substring(7).trim());
                    requireSeatUser(authentication);
                    accessor.setUser(authentication);
                } else if (command != StompCommand.DISCONNECT) {
                    requireSeatUser(accessor.getUser());
                    if (command == StompCommand.SEND) {
                        if (!"/app/shows/select-seat".equals(accessor.getDestination())) {
                            throw new AccessDeniedException("Seat messages must target /app/shows/select-seat");
                        }
                    } else if (command == StompCommand.SUBSCRIBE) {
                        String destination = accessor.getDestination();
                        if (destination == null || !destination.matches("/topic/shows/[1-9][0-9]*/seats")) {
                            throw new AccessDeniedException("Only a single show's seat topic may be subscribed to");
                        }
                    } else if (command != null && command != StompCommand.UNSUBSCRIBE
                            && command != StompCommand.ACK && command != StompCommand.NACK) {
                        throw new AccessDeniedException("Unsupported client STOMP command");
                    }
                }
                return message;
            }
        });
    }

    private static void requireSeatUser(java.security.Principal principal) {
        if (!(principal instanceof Authentication authentication) || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken
                || authentication.getName() == null || authentication.getName().isBlank()
                || authentication.getAuthorities().stream().noneMatch(authority ->
                    "ROLE_USER".equals(authority.getAuthority()) || "ROLE_ADMIN".equals(authority.getAuthority()))) {
            throw new AccessDeniedException("An authenticated seat user is required");
        }
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        String[] origins = allowedOrigins.toArray(String[]::new);
        registry.addEndpoint("/ws/seats").setAllowedOrigins(origins).withSockJS();
        registry.addEndpoint("/ws/seats").setAllowedOrigins(origins);
    }
}
