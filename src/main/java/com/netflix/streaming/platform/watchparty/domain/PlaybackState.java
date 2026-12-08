package com.netflix.streaming.platform.watchparty.domain;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Authoritative playback synchronization state owned by the backend.
 *
 * <p>Formula:
 * <pre>
 *   expectedPosition = anchorPosition + (serverNow - anchorServerTime) * playbackRate
 * </pre>
 * Every state transition increments {@code sequence}. Clients discard stale sequence messages.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class PlaybackState {

    @Builder.Default
    private PlaybackStatus status = PlaybackStatus.PAUSED;

    @Builder.Default
    private long positionMs = 0L;

    @Builder.Default
    private long anchorServerTimeMs = System.currentTimeMillis();

    @Builder.Default
    private long sequence = 0L;

    @Builder.Default
    private double playbackRate = 1.0;

    /**
     * Calculates the expected playback position in milliseconds relative to current server time.
     */
    public long calculateExpectedPositionMs(long currentServerTimeMs) {
        if (status == PlaybackStatus.PAUSED) {
            return Math.max(0L, positionMs);
        }
        long elapsed = Math.max(0L, currentServerTimeMs - anchorServerTimeMs);
        return Math.max(0L, positionMs + (long) (elapsed * playbackRate));
    }

    /**
     * Transitions playback to PLAYING starting from current anchor position or calculated offset.
     */
    public void play(long currentServerTimeMs) {
        this.positionMs = calculateExpectedPositionMs(currentServerTimeMs);
        this.anchorServerTimeMs = currentServerTimeMs;
        this.status = PlaybackStatus.PLAYING;
        this.sequence++;
    }

    /**
     * Transitions playback to PAUSED at calculated position.
     */
    public void pause(long currentServerTimeMs) {
        this.positionMs = calculateExpectedPositionMs(currentServerTimeMs);
        this.anchorServerTimeMs = currentServerTimeMs;
        this.status = PlaybackStatus.PAUSED;
        this.sequence++;
    }

    /**
     * Seeks to a specific millisecond offset.
     */
    public void seek(long newPositionMs, long currentServerTimeMs) {
        this.positionMs = Math.max(0L, newPositionMs);
        this.anchorServerTimeMs = currentServerTimeMs;
        this.sequence++;
    }
}
