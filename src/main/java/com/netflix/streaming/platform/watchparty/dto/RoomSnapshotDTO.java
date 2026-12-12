package com.netflix.streaming.platform.watchparty.dto;

import com.netflix.streaming.platform.watchparty.domain.RoomStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RoomSnapshotDTO {
    private String roomId;
    private Long contentId;
    private RoomStatus status;
    private Long hostUserId;
    private PlaybackStateDTO playbackState;
    private List<ParticipantDTO> participants;
    private int participantCount;
    private int maxParticipants;
    private long serverTimeMs;
    private long createdAtMs;
    private LiveKitTokenDTO liveKit;
}

