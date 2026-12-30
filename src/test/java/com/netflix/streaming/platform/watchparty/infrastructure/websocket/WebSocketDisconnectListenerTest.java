package com.netflix.streaming.platform.watchparty.infrastructure.websocket;

import com.netflix.streaming.platform.watchparty.domain.Participant;
import com.netflix.streaming.platform.watchparty.domain.ParticipantStatus;
import com.netflix.streaming.platform.watchparty.domain.RoomStatus;
import com.netflix.streaming.platform.watchparty.domain.WatchRoom;
import com.netflix.streaming.platform.watchparty.infrastructure.WatchRoomRepository;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto.RoomEvent;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto.RoomEventType;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.service.RoomEventPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class WebSocketDisconnectListenerTest {

    @InjectMocks
    private WebSocketDisconnectListener disconnectListener;

    @Mock
    private WatchRoomRepository watchRoomRepository;

    @Mock
    private RoomEventPublisher eventPublisher;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    void testUnexpectedDisconnect_marksParticipantReconnecting_andBroadcastsEvent() {
        Participant guest = Participant.builder()
                .userId(20L)
                .status(ParticipantStatus.ACTIVE)
                .displayName("Guest Alice")
                .build();

        WatchRoom room = WatchRoom.builder()
                .roomId("room-xyz")
                .status(RoomStatus.OPEN)
                .participants(new HashMap<>(Map.of(20L, guest)))
                .build();

        when(watchRoomRepository.findById("room-xyz")).thenReturn(Optional.of(room));

        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.DISCONNECT);
        Map<String, Object> sessionAttributes = new HashMap<>();
        sessionAttributes.put("subscribedRoomId", "room-xyz");
        sessionAttributes.put("userId", 20L);
        accessor.setSessionAttributes(sessionAttributes);

        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        SessionDisconnectEvent event = new SessionDisconnectEvent(this, message, "sess-1", CloseStatus.NORMAL);

        disconnectListener.onApplicationEvent(event);

        assertEquals(ParticipantStatus.RECONNECTING, guest.getStatus());
        assertNotNull(guest.getDisconnectAtMs());
        verify(watchRoomRepository, times(1)).save(room);

        ArgumentCaptor<RoomEvent> eventCaptor = ArgumentCaptor.forClass(RoomEvent.class);
        verify(eventPublisher, times(1)).publishToRoom(eq("room-xyz"), eventCaptor.capture());

        RoomEvent published = eventCaptor.getValue();
        assertEquals(RoomEventType.PARTICIPANT_RECONNECTING, published.getType());
    }
}

