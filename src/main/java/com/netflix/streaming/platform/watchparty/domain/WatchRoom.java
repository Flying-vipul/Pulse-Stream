package com.netflix.streaming.platform.watchparty.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.HashMap;
import java.util.Map;

/**
 * Root domain aggregate representing a temporary Watch Party room stored in Redis.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class WatchRoom {

    /** Opaque UUID room identifier */
    private String roomId;

    /** PulseStream Content ID (Movie) */
    private Long contentId;

    /** Authoritative Host User ID */
    private Long hostUserId;

    /** SHA-256 hash of active invitation secret (never stores raw token) */
    private String invitationTokenHash;

    /** Current room lifecycle status */
    @Builder.Default
    private RoomStatus status = RoomStatus.OPEN;

    /** Authoritative playback synchronization state */
    @Builder.Default
    private PlaybackState playbackState = new PlaybackState();

    /** Admitted participants keyed by PulseStream User ID (ensures 1 slot per account) */
    @Builder.Default
    private Map<Long, Participant> participants = new HashMap<>();

    /** Room creation epoch milliseconds */
    private long createdAtMs;

    /** Epoch milliseconds when room was closed (null while OPEN) */
    private Long closedAtMs;

    /** Maximum allowed participants including host */
    @Builder.Default
    private int maxParticipants = 10;

    /**
     * Counts participants currently occupying a room slot (ACTIVE or RECONNECTING).
     */
    @JsonIgnore
    public int getOccupiedSlotCount() {
        if (participants == null) return 0;
        return (int) participants.values().stream()
                .filter(p -> p.getStatus() != ParticipantStatus.LEFT)
                .count();
    }

    /**
     * Checks if room has reached capacity.
     */
    @JsonIgnore
    public boolean isFull() {
        return getOccupiedSlotCount() >= maxParticipants;
    }

    /**
     * Verifies if the given user ID is the authoritative host.
     */
    public boolean isHost(Long userId) {
        return hostUserId != null && hostUserId.equals(userId);
    }

    /**
     * Checks whether a user is an admitted room member (ACTIVE or RECONNECTING).
     */
    public boolean isAdmittedMember(Long userId) {
        if (participants == null || userId == null) return false;
        Participant p = participants.get(userId);
        return p != null && p.getStatus() != ParticipantStatus.LEFT;
    }

    /**
     * Adds a new participant or re-activates an existing reconnecting participant slot.
     */
    public void admitOrReactivate(Participant participant) {
        if (this.participants == null) {
            this.participants = new HashMap<>();
        }
        Participant existing = this.participants.get(participant.getUserId());
        if (existing != null) {
            existing.setStatus(ParticipantStatus.ACTIVE);
            existing.setDisconnectAtMs(null);
            existing.setLastSeenAtMs(System.currentTimeMillis());
            existing.setProfileId(participant.getProfileId());
            existing.setDisplayName(participant.getDisplayName());
            existing.setAvatarUrl(participant.getAvatarUrl());
            if (participant.getLivekitParticipantId() != null) {
                existing.setLivekitParticipantId(participant.getLivekitParticipantId());
            }
        } else {
            this.participants.put(participant.getUserId(), participant);
        }
    }

    /**
     * Marks a participant as RECONNECTING (starts the 90-second grace window).
     */
    public void markReconnecting(Long userId, long nowMs) {
        if (participants == null || userId == null) return;
        Participant p = participants.get(userId);
        if (p != null && p.getStatus() == ParticipantStatus.ACTIVE) {
            p.setStatus(ParticipantStatus.RECONNECTING);
            p.setDisconnectAtMs(nowMs);
        }
    }

    /**
     * Marks a participant as LEFT (releases their slot).
     */
    public void markLeft(Long userId) {
        if (participants == null || userId == null) return;
        Participant p = participants.get(userId);
        if (p != null) {
            p.setStatus(ParticipantStatus.LEFT);
            p.setDisconnectAtMs(null);
        }
    }

    /**
     * Checks if the host was disconnected and their grace period has expired.
     */
    public boolean isHostGraceExpired(long nowMs, long graceMs) {
        if (hostUserId == null || participants == null) return false;
        Participant host = participants.get(hostUserId);
        if (host != null && host.getStatus() == ParticipantStatus.RECONNECTING) {
            Long disc = host.getDisconnectAtMs();
            return disc != null && (nowMs - disc) > graceMs;
        }
        return false;
    }

    /**
     * Evicts any reconnecting guest whose grace period has expired, releasing their slot.
     * Returns true if any participant was evicted.
     */
    public boolean evictExpiredGuests(long nowMs, long graceMs) {
        if (participants == null) return false;
        boolean changed = false;
        for (Participant p : participants.values()) {
            if (!isHost(p.getUserId()) && p.getStatus() == ParticipantStatus.RECONNECTING) {
                Long disc = p.getDisconnectAtMs();
                if (disc != null && (nowMs - disc) > graceMs) {
                    p.setStatus(ParticipantStatus.LEFT);
                    p.setDisconnectAtMs(null);
                    changed = true;
                }
            }
        }
        return changed;
    }

    /**
     * Checks if there are any remaining participants in the room (ACTIVE or RECONNECTING).
     */
    @JsonIgnore
    public boolean hasRemainingParticipants() {
        return getOccupiedSlotCount() > 0;
    }

    /**
     * Closes the room.
     */
    public void close(long nowMs) {
        this.status = RoomStatus.CLOSED;
        this.closedAtMs = nowMs;
        if (this.playbackState != null) {
            this.playbackState.pause(nowMs);
        }
    }
}
