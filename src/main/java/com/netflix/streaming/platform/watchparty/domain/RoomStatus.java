package com.netflix.streaming.platform.watchparty.domain;

/**
 * Lifecycle status of a Watch Party room.
 */
public enum RoomStatus {
    /** Room is open, accepting participants, and ready for playback synchronization */
    OPEN,

    /** Room has concluded or was terminated; cannot be joined */
    CLOSED
}
