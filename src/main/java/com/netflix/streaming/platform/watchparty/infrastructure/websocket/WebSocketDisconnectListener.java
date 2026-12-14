package com.netflix.streaming.platform.watchparty.infrastructure.websocket;

import com.netflix.streaming.platform.watchparty.domain.Participant;
import com.netflix.streaming.platform.watchparty.domain.ParticipantStatus;
import com.netflix.streaming.platform.watchparty.domain.RoomStatus;
import com.netflix.streaming.platform.watchparty.domain.WatchRoom;
import com.netflix.streaming.platform.watchparty.dto.ParticipantDTO;
import com.netflix.streaming.platform.watchparty.infrastructure.WatchRoomRepository;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto.RoomEvent;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto.RoomEventType;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.service.RoomEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationListener;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.util.Map;

/**
 * Handles unexpected WebSocket connection drops.
 *
 * <p>A network disconnection is not treated as an intentional leave. The participant
 * enters the {@code RECONNECTING} state and their slot/position is reserved for the
 * configured grace period (90 seconds).
 */
@Component
public class WebSocketDisconnectListener implements ApplicationListener<SessionDisconnectEvent> {

    private static final Logger log = LoggerFactory.getLogger(WebSocketDisconnectListener.class);

    private final WatchRoomRepository watchRoomRepository;
    private final RoomEventPublisher eventPublisher;

    public WebSocketDisconnectListener(WatchRoomRepository watchRoomRepository,
                                       RoomEventPublisher eventPublisher) {
        this.watchRoomRepository = watchRoomRepository;
        this.eventPublisher = eventPublisher;
    }

    @Override
    public void onApplicationEvent(SessionDisconnectEvent event) {
        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(event.getMessage());
        Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
        if (sessionAttributes == null) {
            return;
        }

        String roomId = (String) sessionAttributes.get("subscribedRoomId");
        Long userId = (Long) sessionAttributes.get("userId");

        if (roomId == null || userId == null) {
            return;
        }

        log.info("WebSocket disconnect detected for user {} in room {}", userId, roomId);

        watchRoomRepository.findById(roomId).ifPresent(room -> {
            if (room.getStatus() != RoomStatus.OPEN) {
                return;
            }

            Participant participant = room.getParticipants().get(userId);
            if (participant != null && participant.getStatus() == ParticipantStatus.ACTIVE) {
                long now = System.currentTimeMillis();
                room.markReconnecting(userId, now);
                watchRoomRepository.save(room);

                log.info("Participant {} in room {} marked RECONNECTING (90s grace active)", userId, roomId);
                eventPublisher.publishToRoom(roomId,
                        RoomEvent.of(RoomEventType.PARTICIPANT_RECONNECTING, roomId, ParticipantDTO.from(participant)));
            }
        });
    }
}
