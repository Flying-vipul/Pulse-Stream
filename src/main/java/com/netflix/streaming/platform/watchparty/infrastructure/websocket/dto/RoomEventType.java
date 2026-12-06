package com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto;

/**
 * Event types broadcast to room subscribers over STOMP topics.
 */
public enum RoomEventType {
    ROOM_SNAPSHOT,
    PARTICIPANT_JOINED,
    PARTICIPANT_LEFT,
    PARTICIPANT_RECONNECTING,
    PARTICIPANT_RECONNECTED,
    PLAYBACK_STATE,
    ROOM_CLOSED,
    ROOM_ERROR
}

