package com.netflix.streaming.platform.watchparty.infrastructure.websocket;

import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * Spring STOMP over WebSocket configuration for Watch Party real-time room communication.
 */
@Configuration
@EnableWebSocketMessageBroker
public class WatchPartySocketConfig implements WebSocketMessageBrokerConfigurer {

    private final WebSocketAuthInterceptor authInterceptor;

    public WatchPartySocketConfig(WebSocketAuthInterceptor authInterceptor) {
        this.authInterceptor = authInterceptor;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        // Native STOMP over WebSocket endpoint with wildcard origin patterns
        registry.addEndpoint("/ws/watch-party")
                .setAllowedOriginPatterns("*");
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        // Simple in-memory broker for single backend deployment
        registry.enableSimpleBroker("/topic", "/queue");

        // Destination prefix for application commands routed to @MessageMapping handlers
        registry.setApplicationDestinationPrefixes("/app");

        // Destination prefix for private, user-targeted notifications
        registry.setUserDestinationPrefix("/user");
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        // Authenticate CONNECT frames and validate SUBSCRIBE/SEND before handlers execute
        registration.interceptors(authInterceptor);
    }
}

