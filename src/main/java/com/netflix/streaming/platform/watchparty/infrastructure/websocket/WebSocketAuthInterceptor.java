package com.netflix.streaming.platform.watchparty.infrastructure.websocket;

import com.netflix.streaming.platform.model.User;
import com.netflix.streaming.platform.repositories.UserRepository;
import com.netflix.streaming.platform.security.jwt.JwtUtils;
import com.netflix.streaming.platform.service.UserDetailsImpl;
import com.netflix.streaming.platform.watchparty.domain.RoomStatus;
import com.netflix.streaming.platform.watchparty.domain.WatchRoom;
import com.netflix.streaming.platform.watchparty.infrastructure.WatchRoomRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.stereotype.Component;

import java.security.Principal;

/**
 * Inbound STOMP channel interceptor enforcing JWT authentication and subscription authorization.
 *
 * <p>Execution priority: {@code Ordered.HIGHEST_PRECEDENCE + 99} to ensure authentication
 * is populated on the message session before any Spring authorization or dispatch handlers.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 99)
public class WebSocketAuthInterceptor implements ChannelInterceptor {

    private static final Logger log = LoggerFactory.getLogger(WebSocketAuthInterceptor.class);

    private final JwtUtils jwtUtils;
    private final UserDetailsService userDetailsService;
    private final WatchRoomRepository watchRoomRepository;
    private final UserRepository userRepository;

    public WebSocketAuthInterceptor(JwtUtils jwtUtils,
                                  UserDetailsService userDetailsService,
                                  WatchRoomRepository watchRoomRepository,
                                  UserRepository userRepository) {
        this.jwtUtils = jwtUtils;
        this.userDetailsService = userDetailsService;
        this.watchRoomRepository = watchRoomRepository;
        this.userRepository = userRepository;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null) {
            return message;
        }

        StompCommand command = accessor.getCommand();
        if (command == null) {
            return message;
        }

        if (StompCommand.CONNECT.equals(command)) {
            if (!accessor.isMutable()) {
                StompHeaderAccessor mutableAccessor = StompHeaderAccessor.create(StompCommand.CONNECT);
                mutableAccessor.copyHeaders(accessor.getMessageHeaders());
                mutableAccessor.setLeaveMutable(true);
                handleConnect(mutableAccessor);
                return MessageBuilder.createMessage(message.getPayload(), mutableAccessor.getMessageHeaders());
            }
            handleConnect(accessor);
        } else if (StompCommand.SUBSCRIBE.equals(command)) {
            handleSubscribe(accessor);
        } else if (StompCommand.SEND.equals(command)) {
            handleSend(accessor);
        }

        return message;
    }

    private void handleConnect(StompHeaderAccessor accessor) {
        String authHeader = accessor.getFirstNativeHeader("Authorization");
        if (authHeader == null) {
            authHeader = accessor.getFirstNativeHeader("authorization");
        }

        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            log.warn("STOMP CONNECT rejected: missing or malformed Authorization header");
            throw new IllegalArgumentException("Missing or malformed Authorization header in STOMP CONNECT frame.");
        }

        String token = authHeader.substring(7);
        if (!jwtUtils.validateJwtToken(token)) {
            log.warn("STOMP CONNECT rejected: invalid or expired JWT token");
            throw new IllegalArgumentException("Invalid or expired JWT token in STOMP CONNECT frame.");
        }

        String email = jwtUtils.getEmailByJwtToken(token);
        UserDetails userDetails = userDetailsService.loadUserByUsername(email);

        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());

        accessor.setUser(authentication);

        if (accessor.getSessionAttributes() != null) {
            if (userDetails instanceof UserDetailsImpl impl) {
                accessor.getSessionAttributes().put("userId", impl.getId());
            }
            accessor.getSessionAttributes().put("username", email);
        }

        log.debug("STOMP session authenticated for principal [email hidden]");
    }

    private void handleSubscribe(StompHeaderAccessor accessor) {
        String destination = accessor.getDestination();
        if (destination == null) {
            return;
        }

        if (destination.startsWith("/topic/watch-parties/")) {
            String sub = destination.substring("/topic/watch-parties/".length());
            String roomId = sub.contains("/") ? sub.substring(0, sub.indexOf('/')) : sub;

            Principal principal = accessor.getUser();
            if (principal == null) {
                log.warn("STOMP SUBSCRIBE rejected: unauthenticated subscription to {}", destination);
                throw new AccessDeniedException("Unauthenticated subscription attempt.");
            }

            Long userId = resolveUserId(principal, accessor);
            if (userId == null) {
                log.warn("STOMP SUBSCRIBE rejected: could not resolve user ID from principal");
                throw new AccessDeniedException("Cannot resolve authenticated user identity.");
            }

            WatchRoom room = watchRoomRepository.findById(roomId).orElse(null);
            if (room == null || room.getStatus() != RoomStatus.OPEN || !room.isAdmittedMember(userId)) {
                log.warn("STOMP SUBSCRIBE rejected: user {} not admitted to room {}", userId, roomId);
                throw new AccessDeniedException("Subscription forbidden: user is not an admitted member of room " + roomId);
            }

            if (accessor.getSessionAttributes() != null) {
                accessor.getSessionAttributes().put("subscribedRoomId", roomId);
                accessor.getSessionAttributes().put("userId", userId);
            }

            log.info("Authorized user {} subscribed to room {}", userId, roomId);
        }
    }

    private void handleSend(StompHeaderAccessor accessor) {
        String destination = accessor.getDestination();
        if (destination == null) {
            return;
        }

        // Clients must never publish directly to broker topics or private queues
        if (destination.startsWith("/topic/") || destination.startsWith("/queue/")) {
            log.warn("STOMP SEND rejected: client attempted direct publish to broker destination {}", destination);
            throw new AccessDeniedException("Direct publishing to broker topics is forbidden. Send via /app destinations.");
        }
    }

    private Long resolveUserId(Principal principal, StompHeaderAccessor accessor) {
        if (accessor != null && accessor.getSessionAttributes() != null) {
            Long cachedId = (Long) accessor.getSessionAttributes().get("userId");
            if (cachedId != null) {
                return cachedId;
            }
        }

        if (principal instanceof Authentication auth) {
            if (auth.getPrincipal() instanceof UserDetailsImpl impl) {
                return impl.getId();
            }
            String email = auth.getName();
            if (email != null) {
                return userRepository.findByEmail(email).map(User::getId).orElse(null);
            }
        }
        return null;
    }
}

