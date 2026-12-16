package com.netflix.streaming.platform.payload;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class HeartbeatRequest {
    private Long contentId;
    private Long episodeId;
    private int positionSeconds;

    private Integer durationSeconds;

    public HeartbeatRequest(Long contentId, Long episodeId, int positionSeconds) {
        this.contentId = contentId;
        this.episodeId = episodeId;
        this.positionSeconds = positionSeconds;
        this.durationSeconds = null;
    }
}
