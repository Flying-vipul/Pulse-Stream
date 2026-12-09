package com.netflix.streaming.platform.watchparty.infrastructure.websocket.service;

import com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto.ErrorMessage;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto.RoomEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

/**
 * Service implementation for STOMP room event publishing.
 */
@Service
public class RoomEventPublisherImpl implements RoomEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(RoomEventPublisherImpl.class);

    private static final String ROOM_TOPIC_PREFIX = "/topic/watch-parties/";
    private static final String USER_ERROR_QUEUE = "/queue/watch-party-errors";
    private static final String USER_SYNC_QUEUE = "/queue/watch-party-sync";

    private final SimpMessagingTemplate messagingTemplate;

    public RoomEventPublisherImpl(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    @Override
    public void publishToRoom(String roomId, RoomEvent event) {
        String destination = ROOM_TOPIC_PREFIX + roomId;
        log.debug("Publishing event {} to {}", event.getType(), destination);
        messagingTemplate.convertAndSend(destination, event);
    }

    @Override
    public void sendErrorToUser(String username, String code, String message) {
        if (username == null) {
            log.warn("Cannot send error to null username: [{}] {}", code, message);
            return;
        }
        ErrorMessage error = ErrorMessage.of(code, message);
        log.debug("Sending error [{}] to user {} on {}", code, username, USER_ERROR_QUEUE);
        messagingTemplate.convertAndSendToUser(username, USER_ERROR_QUEUE, error);
    }

    @Override
    public void sendSnapshotToUser(String username, String roomId, Object snapshot) {
        if (username == null) {
            log.warn("Cannot send snapshot to null username for room {}", roomId);
            return;
        }
        log.debug("Sending snapshot for room {} to user {} on {}", roomId, username, USER_SYNC_QUEUE);
        messagingTemplate.convertAndSendToUser(username, USER_SYNC_QUEUE, snapshot);
    }
}

