package com.netflix.streaming.platform.watchparty.infrastructure.websocket;

import com.netflix.streaming.platform.model.User;
import com.netflix.streaming.platform.repositories.UserRepository;
import com.netflix.streaming.platform.security.jwt.JwtUtils;
import com.netflix.streaming.platform.service.UserDetailsImpl;
import com.netflix.streaming.platform.watchparty.domain.Participant;
import com.netflix.streaming.platform.watchparty.domain.ParticipantStatus;
import com.netflix.streaming.platform.watchparty.domain.RoomStatus;
import com.netflix.streaming.platform.watchparty.domain.WatchRoom;
import com.netflix.streaming.platform.watchparty.infrastructure.WatchRoomRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class WebSocketAuthInterceptorTest {

    @InjectMocks
    private WebSocketAuthInterceptor interceptor;

    @Mock
    private JwtUtils jwtUtils;

    @Mock
    private UserDetailsService userDetailsService;

    @Mock
    private WatchRoomRepository watchRoomRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private MessageChannel messageChannel;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    void testConnect_withValidToken_setsAuthenticatedPrincipal() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.setLeaveMutable(true);
        accessor.setNativeHeader("Authorization", "Bearer valid-jwt-token");
        accessor.setSessionAttributes(new HashMap<>());

        UserDetails userDetails = new UserDetailsImpl(10L, "John", "john@example.com", "pass",
                List.of(new SimpleGrantedAuthority("ROLE_USER")), true, null);

        when(jwtUtils.validateJwtToken("valid-jwt-token")).thenReturn(true);
        when(jwtUtils.getEmailByJwtToken("valid-jwt-token")).thenReturn("john@example.com");
        when(userDetailsService.loadUserByUsername("john@example.com")).thenReturn(userDetails);

        Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        Message<?> result = interceptor.preSend(message, messageChannel);

        assertNotNull(result);
        StompHeaderAccessor resultAccessor = StompHeaderAccessor.wrap(result);
        assertNotNull(resultAccessor.getUser());
        assertEquals("john@example.com", resultAccessor.getUser().getName());
        assertEquals(10L, resultAccessor.getSessionAttributes().get("userId"));
    }

    @Test
    void testConnect_withMissingAuthHeader_throwsException() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                interceptor.preSend(message, messageChannel));
        assertTrue(ex.getMessage().contains("Authorization header"));
    }

    @Test
    void testConnect_withInvalidToken_throwsException() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.setNativeHeader("Authorization", "Bearer invalid-jwt");

        when(jwtUtils.validateJwtToken("invalid-jwt")).thenReturn(false);

        Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                interceptor.preSend(message, messageChannel));
        assertTrue(ex.getMessage().contains("Invalid or expired JWT"));
    }

    @Test
    void testSubscribe_toRoomTopic_whenAdmittedMember_succeeds() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination("/topic/watch-parties/room-123");
        accessor.setSessionAttributes(new HashMap<>());

        UserDetailsImpl userDetails = new UserDetailsImpl(10L, "John", "john@example.com", "pass",
                List.of(new SimpleGrantedAuthority("ROLE_USER")), true, null);
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());
        accessor.setUser(auth);

        WatchRoom room = WatchRoom.builder()
                .roomId("room-123")
                .status(RoomStatus.OPEN)
                .participants(new HashMap<>(Map.of(
                        10L, Participant.builder().userId(10L).status(ParticipantStatus.ACTIVE).build()
                )))
                .build();

        when(watchRoomRepository.findById("room-123")).thenReturn(Optional.of(room));

        Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        Message<?> result = interceptor.preSend(message, messageChannel);

        assertNotNull(result);
        assertEquals("room-123", accessor.getSessionAttributes().get("subscribedRoomId"));
    }

    @Test
    void testSubscribe_toRoomTopic_whenNotAdmitted_throwsAccessDeniedException() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination("/topic/watch-parties/room-123");
        accessor.setSessionAttributes(new HashMap<>());

        UserDetailsImpl userDetails = new UserDetailsImpl(99L, "Stranger", "stranger@example.com", "pass",
                List.of(new SimpleGrantedAuthority("ROLE_USER")), true, null);
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());
        accessor.setUser(auth);

        WatchRoom room = WatchRoom.builder()
                .roomId("room-123")
                .status(RoomStatus.OPEN)
                .participants(new HashMap<>(Map.of(
                        10L, Participant.builder().userId(10L).status(ParticipantStatus.ACTIVE).build()
                )))
                .build();

        when(watchRoomRepository.findById("room-123")).thenReturn(Optional.of(room));

        Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThrows(AccessDeniedException.class, () ->
                interceptor.preSend(message, messageChannel));
    }

    @Test
    void testSubscribe_toRoomTopic_whenRoomClosed_throwsAccessDeniedException() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination("/topic/watch-parties/room-123");
        accessor.setSessionAttributes(new HashMap<>());

        UserDetailsImpl userDetails = new UserDetailsImpl(10L, "John", "john@example.com", "pass",
                List.of(new SimpleGrantedAuthority("ROLE_USER")), true, null);
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());
        accessor.setUser(auth);

        WatchRoom room = WatchRoom.builder()
                .roomId("room-123")
                .status(RoomStatus.CLOSED)
                .participants(new HashMap<>(Map.of(
                        10L, Participant.builder().userId(10L).status(ParticipantStatus.ACTIVE).build()
                )))
                .build();

        when(watchRoomRepository.findById("room-123")).thenReturn(Optional.of(room));

        Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThrows(AccessDeniedException.class, () ->
                interceptor.preSend(message, messageChannel));
    }

    @Test
    void testSend_toRestrictedTopic_throwsAccessDeniedException() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);
        accessor.setDestination("/topic/watch-parties/room-123");

        Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        AccessDeniedException ex = assertThrows(AccessDeniedException.class, () ->
                interceptor.preSend(message, messageChannel));
        assertTrue(ex.getMessage().contains("Direct publishing to broker topics is forbidden"));
    }

    @Test
    void testSend_toRestrictedQueue_throwsAccessDeniedException() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);
        accessor.setDestination("/queue/watch-party-errors");

        Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        AccessDeniedException ex = assertThrows(AccessDeniedException.class, () ->
                interceptor.preSend(message, messageChannel));
        assertTrue(ex.getMessage().contains("Direct publishing to broker topics is forbidden"));
    }
}

