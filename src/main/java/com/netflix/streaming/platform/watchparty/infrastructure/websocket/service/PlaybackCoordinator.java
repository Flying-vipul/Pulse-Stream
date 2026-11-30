package com.netflix.streaming.platform.watchparty.infrastructure.websocket.service;

import com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto.PlaybackCommandMessage;

/**
 * Service interface for authoritative playback coordination and guest synchronization.
 */
public interface PlaybackCoordinator {

    /**
     * Processes an authoritative playback command (PLAY, PAUSE, SEEK) issued by the host.
     *
     * @param roomId Watch party room ID
     * @param userId Authenticated user ID of the caller
     * @param username Authenticated email/username of the caller (for private error dispatch)
     * @param command Inbound playback command message
     */
    void handlePlaybackCommand(String roomId, Long userId, String username, PlaybackCommandMessage command);

    /**
     * Handles a synchronization request from a room participant (host or guest).
     *
     * @param roomId Watch party room ID
     * @param userId Authenticated user ID of the caller
     * @param username Authenticated email/username of the caller
     */
    void handleSyncRequest(String roomId, Long userId, String username);
}

