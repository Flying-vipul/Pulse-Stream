package com.netflix.streaming.platform.watchparty.controller;

import com.netflix.streaming.platform.watchparty.application.WatchPartyService;
import com.netflix.streaming.platform.watchparty.dto.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.*;

class WatchPartyControllerTest {

    @InjectMocks
    private WatchPartyController controller;

    @Mock
    private WatchPartyService watchPartyService;

    @Mock
    private Authentication auth;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    void testCreateRoom() {
        CreateRoomRequest request = new CreateRoomRequest(1L, 10L);
        CreateRoomResponse response = CreateRoomResponse.builder()
                .roomId("room-123")
                .contentId(1L)
                .rawInviteToken("raw-token")
                .build();

        when(watchPartyService.createRoom(auth, request)).thenReturn(response);

        ResponseEntity<CreateRoomResponse> entity = controller.createRoom(auth, request);

        assertEquals(HttpStatus.CREATED, entity.getStatusCode());
        assertNotNull(entity.getBody());
        assertEquals("room-123", entity.getBody().getRoomId());
    }

    @Test
    void testGetRoomSnapshot() {
        RoomSnapshotDTO snapshot = RoomSnapshotDTO.builder().roomId("room-123").build();
        when(watchPartyService.getRoomSnapshot(auth, "room-123")).thenReturn(snapshot);

        ResponseEntity<RoomSnapshotDTO> entity = controller.getRoomSnapshot(auth, "room-123");

        assertEquals(HttpStatus.OK, entity.getStatusCode());
        assertEquals("room-123", entity.getBody().getRoomId());
    }

    @Test
    void testJoinRoom() {
        JoinRoomRequest request = new JoinRoomRequest("raw-token", 20L);
        RoomSnapshotDTO snapshot = RoomSnapshotDTO.builder().roomId("room-123").build();
        when(watchPartyService.joinRoom(auth, "room-123", request)).thenReturn(snapshot);

        ResponseEntity<RoomSnapshotDTO> entity = controller.joinRoom(auth, "room-123", request);

        assertEquals(HttpStatus.OK, entity.getStatusCode());
        assertEquals("room-123", entity.getBody().getRoomId());
    }

    @Test
    void testLeaveRoom() {
        ResponseEntity<Map<String, Object>> entity = controller.leaveRoom(auth, "room-123");

        assertEquals(HttpStatus.OK, entity.getStatusCode());
        verify(watchPartyService, times(1)).leaveRoom(auth, "room-123");
    }

    @Test
    void testCloseRoom() {
        ResponseEntity<Map<String, Object>> entity = controller.closeRoom(auth, "room-123");

        assertEquals(HttpStatus.OK, entity.getStatusCode());
        verify(watchPartyService, times(1)).closeRoom(auth, "room-123");
    }

    @Test
    void testRotateInvitation() {
        RotateInviteResponse response = RotateInviteResponse.builder()
                .roomId("room-123")
                .rawInviteToken("new-raw-token")
                .build();
        when(watchPartyService.rotateInvitation(auth, "room-123")).thenReturn(response);

        ResponseEntity<RotateInviteResponse> entity = controller.rotateInvitation(auth, "room-123");

        assertEquals(HttpStatus.OK, entity.getStatusCode());
        assertEquals("new-raw-token", entity.getBody().getRawInviteToken());
    }
}

