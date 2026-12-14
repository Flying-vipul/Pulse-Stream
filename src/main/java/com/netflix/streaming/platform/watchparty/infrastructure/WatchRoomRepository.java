package com.netflix.streaming.platform.watchparty.infrastructure;

import com.netflix.streaming.platform.watchparty.domain.WatchRoom;

import java.time.Duration;
import java.util.Optional;

/**
 * Persistence contract for temporary Watch Party room state in Redis.
 */
public interface WatchRoomRepository {

    /**
     * Persists room state with the specified time-to-live.
     */
    WatchRoom save(WatchRoom room, Duration ttl);

    /**
     * Persists room state preserving existing TTL (or defaulting to 4 hours).
     */
    WatchRoom save(WatchRoom room);

    /**
     * Finds room by its opaque UUID roomId.
     */
    Optional<WatchRoom> findById(String roomId);

    /**
     * Finds roomId associated with an invitation token hash.
     */
    Optional<String> findRoomIdByInviteTokenHash(String tokenHash);

    /**
     * Maps an invitation token hash to a roomId with the specified TTL.
     */
    void linkInviteTokenHash(String tokenHash, String roomId, Duration ttl);

    /**
     * Deletes an invitation token hash mapping (e.g. during rotation).
     */
    void unlinkInviteTokenHash(String tokenHash);

    /**
     * Deletes a room and associated resources from Redis.
     */
    void deleteById(String roomId);

    /**
     * Checks if a room exists in Redis.
     */
    boolean existsById(String roomId);
}

