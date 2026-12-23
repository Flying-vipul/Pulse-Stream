package com.netflix.streaming.platform.watchparty.controller;

import com.netflix.streaming.platform.watchparty.application.WatchPartyService;
import com.netflix.streaming.platform.watchparty.dto.*;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Authoritative Watch Party REST API.
 * All endpoints require authentication via PulseStream JWT.
 */
@RestController
@RequestMapping("/api/watch-parties")
public class WatchPartyController {

    @Autowired
    private WatchPartyService watchPartyService;

    /**
     * 1. Create a new Watch Party room.
     * Automatically admits the authenticated user as host.
     * Returns the raw invitation token exactly once.
     */
    @PostMapping
    public ResponseEntity<CreateRoomResponse> createRoom(
            Authentication authentication,
            @Valid @RequestBody CreateRoomRequest request) {
        CreateRoomResponse response = watchPartyService.createRoom(authentication, request);
        return new ResponseEntity<>(response, HttpStatus.CREATED);
    }

    /**
     * 2. Get current room snapshot.
     * Accessible only to admitted room members.
     */
    @GetMapping("/{roomId}")
    public ResponseEntity<RoomSnapshotDTO> getRoomSnapshot(
            Authentication authentication,
            @PathVariable String roomId) {
        RoomSnapshotDTO snapshot = watchPartyService.getRoomSnapshot(authentication, roomId);
        return ResponseEntity.ok(snapshot);
    }

    /**
     * 3. Join an existing room via invitation token.
     * Enforces slot limits, token verification, and admissions.
     */
    @PostMapping("/{roomId}/join")
    public ResponseEntity<RoomSnapshotDTO> joinRoom(
            Authentication authentication,
            @PathVariable String roomId,
            @Valid @RequestBody JoinRoomRequest request) {
        RoomSnapshotDTO snapshot = watchPartyService.joinRoom(authentication, roomId, request);
        return ResponseEntity.ok(snapshot);
    }

    /**
     * 4. Leave a room.
     * If host leaves, closes room immediately. If guest leaves, releases slot.
     */
    @PostMapping("/{roomId}/leave")
    public ResponseEntity<Map<String, Object>> leaveRoom(
            Authentication authentication,
            @PathVariable String roomId) {
        watchPartyService.leaveRoom(authentication, roomId);
        return ResponseEntity.ok(Map.of("success", true, "message", "Left room successfully."));
    }

    /**
     * 5. Explicitly close a room (Host only).
     */
    @DeleteMapping("/{roomId}")
    public ResponseEntity<Map<String, Object>> closeRoom(
            Authentication authentication,
            @PathVariable String roomId) {
        watchPartyService.closeRoom(authentication, roomId);
        return ResponseEntity.ok(Map.of("success", true, "message", "Room closed successfully."));
    }

    /**
     * 6. Rotate room invitation secret (Host only).
     * Invalidates prior invitation link.
     */
    @PostMapping("/{roomId}/invite/rotate")
    public ResponseEntity<RotateInviteResponse> rotateInvitation(
            Authentication authentication,
            @PathVariable String roomId) {
        RotateInviteResponse response = watchPartyService.rotateInvitation(authentication, roomId);
        return ResponseEntity.ok(response);
    }
}

