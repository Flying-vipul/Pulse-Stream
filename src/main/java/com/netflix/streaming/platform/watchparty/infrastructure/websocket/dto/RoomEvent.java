package com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Envelope for all real-time events broadcast across the Watch Party topic.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RoomEvent {

    private RoomEventType type;
    private String roomId;
    private Object payload;
    private long timestamp;

    public static RoomEvent of(RoomEventType type, String roomId, Object payload) {
        return RoomEvent.builder()
                .type(type)
                .roomId(roomId)
                .payload(payload)
                .timestamp(System.currentTimeMillis())
                .build();
    }
}

