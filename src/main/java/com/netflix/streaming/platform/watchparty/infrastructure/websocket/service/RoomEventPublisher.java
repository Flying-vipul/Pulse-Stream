package com.netflix.streaming.platform.watchparty.infrastructure.websocket.service;

import com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto.RoomEvent;

/**
 * Service interface for publishing real-time events to room topics and private user queues.
 */
public interface RoomEventPublisher {

    /**
     * Broadcasts an event to all subscribers of /topic/watch-parties/{roomId}.
     *
     * @param roomId Target room ID
     * @param event Room event envelope
     */
    void publishToRoom(String roomId, RoomEvent event);

    /**
     * Sends an error message to a specific authenticated user on /user/queue/watch-party-errors.
     *
     * @param username Authenticated username/email
     * @param code Error code
     * @param message Human-readable error description
     */
    void sendErrorToUser(String username, String code, String message);

    /**
     * Sends a private snapshot/synchronization payload to a specific user on /user/queue/watch-party-sync.
     *
     * @param username Authenticated username/email
     * @param roomId Target room ID
     * @param snapshot Room or playback snapshot payload
     */
    void sendSnapshotToUser(String username, String roomId, Object snapshot);
}

