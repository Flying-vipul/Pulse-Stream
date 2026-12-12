package com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Inbound sync request sent by a participant over STOMP to /app/watch-parties/{roomId}/sync.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SyncRequestMessage {

    /** Client timestamp in milliseconds when request was sent */
    private long clientTimeMs;
}

