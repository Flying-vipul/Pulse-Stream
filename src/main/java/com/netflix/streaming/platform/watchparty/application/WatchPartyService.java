package com.netflix.streaming.platform.watchparty.application;

import com.netflix.streaming.platform.watchparty.dto.*;
import org.springframework.security.core.Authentication;

/**
 * Service contract for Watch Party room lifecycle and participant operations.
 */
public interface WatchPartyService {

    /**
     * Creates a new Watch Party room, auto-admits the host, and returns room details
     * with the raw invitation token (delivered exactly once).
     */
    CreateRoomResponse createRoom(Authentication auth, CreateRoomRequest request);

    /**
     * Retrieves the current room snapshot. Caller must be an admitted room member.
     */
    RoomSnapshotDTO getRoomSnapshot(Authentication auth, String roomId);

    /**
     * Validates invitation token, enforces capacity, and admits participant.
     */
    RoomSnapshotDTO joinRoom(Authentication auth, String roomId, JoinRoomRequest request);

    /**
     * Handles participant departure. If host leaves, closes room. If guest leaves, releases slot.
     */
    void leaveRoom(Authentication auth, String roomId);

    /**
     * Host-only explicit room closure.
     */
    void closeRoom(Authentication auth, String roomId);

    /**
     * Host-only invitation rotation. Returns new raw token exactly once.
     */
    RotateInviteResponse rotateInvitation(Authentication auth, String roomId);
}

