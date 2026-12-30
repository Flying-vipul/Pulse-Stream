package com.netflix.streaming.platform.watchparty.application;

import com.netflix.streaming.platform.exceptions.APIException;
import com.netflix.streaming.platform.model.Profile;
import com.netflix.streaming.platform.model.User;
import com.netflix.streaming.platform.security.AuthUtil;
import com.netflix.streaming.platform.watchparty.config.WatchPartyProperties;
import com.netflix.streaming.platform.watchparty.domain.*;
import com.netflix.streaming.platform.watchparty.dto.CreateRoomRequest;
import com.netflix.streaming.platform.watchparty.dto.CreateRoomResponse;
import com.netflix.streaming.platform.watchparty.dto.RoomSnapshotDTO;
import com.netflix.streaming.platform.watchparty.infrastructure.WatchRoomRepository;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.service.RoomEventPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.core.Authentication;

import java.time.Duration;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class WatchPartyServiceImplTest {

    @InjectMocks
    private WatchPartyServiceImpl watchPartyService;

    @Mock
    private WatchRoomRepository watchRoomRepository;

    @Mock
    private InvitationService invitationService;

    @Mock
    private RoomAdmissionService roomAdmissionService;

    @Mock
    private WatchPartyAccessPolicy accessPolicy;

    @Mock
    private AuthUtil authUtil;

    @Mock
    private WatchPartyProperties properties;

    @Mock
    private RoomEventPublisher roomEventPublisher;

    @Mock
    private LiveKitCredentialService liveKitCredentialService;

    @Mock
    private Authentication auth;

    private User hostUser;
    private Profile hostProfile;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);

        hostUser = new User("Alice", "alice@test.com", "pass");
        hostUser.setId(100L);
        hostUser.setActive(true);

        hostProfile = new Profile();
        hostProfile.setId(10L);
        hostProfile.setProfileName("AliceProfile");

        when(authUtil.requireAuthenticatedUser(auth)).thenReturn(hostUser);
        when(authUtil.requireOwnedProfile(10L, auth)).thenReturn(hostProfile);
        when(properties.getMaxParticipants()).thenReturn(10);
        when(properties.getMaxRoomLifetimeHours()).thenReturn(4);
    }

    @Test
    void testCreateRoom_AutoAdmitsHostAndReturnsRawTokenOnce() {
        when(invitationService.createAndLinkInvitation(any(WatchRoom.class))).thenReturn("raw-secret-123");

        CreateRoomRequest request = new CreateRoomRequest(1L, 10L);
        CreateRoomResponse response = watchPartyService.createRoom(auth, request);

        assertNotNull(response);
        assertNotNull(response.getRoomId());
        assertEquals("raw-secret-123", response.getRawInviteToken());
        assertTrue(response.getInviteFragment().contains("raw-secret-123"));
        assertEquals(1, response.getRoom().getParticipantCount());
        assertEquals(100L, response.getRoom().getHostUserId());
        verify(watchRoomRepository, times(1)).save(any(WatchRoom.class), any(Duration.class));
    }

    @Test
    void testGetRoomSnapshot_AdmittedMemberSucceeds() {
        WatchRoom room = WatchRoom.builder()
                .roomId("room-1")
                .hostUserId(100L)
                .status(RoomStatus.OPEN)
                .playbackState(new PlaybackState())
                .build();
        room.admitOrReactivate(Participant.builder().userId(100L).status(ParticipantStatus.ACTIVE).build());

        when(watchRoomRepository.findById("room-1")).thenReturn(Optional.of(room));

        RoomSnapshotDTO snapshot = watchPartyService.getRoomSnapshot(auth, "room-1");

        assertNotNull(snapshot);
        assertEquals("room-1", snapshot.getRoomId());
    }

    @Test
    void testGetRoomSnapshot_NonMemberDenied() {
        WatchRoom room = WatchRoom.builder()
                .roomId("room-1")
                .hostUserId(999L)
                .status(RoomStatus.OPEN)
                .build(); // hostUser (100L) is not in room

        when(watchRoomRepository.findById("room-1")).thenReturn(Optional.of(room));

        APIException ex = assertThrows(APIException.class,
                () -> watchPartyService.getRoomSnapshot(auth, "room-1"));
        assertTrue(ex.getMessage().contains("Access denied"));
    }

    @Test
    void testLeaveRoom_HostLeavingClosesAndCleansRoom() {
        WatchRoom room = WatchRoom.builder()
                .roomId("room-1")
                .hostUserId(100L)
                .status(RoomStatus.OPEN)
                .build();
        room.admitOrReactivate(Participant.builder().userId(100L).status(ParticipantStatus.ACTIVE).build());

        when(watchRoomRepository.findById("room-1")).thenReturn(Optional.of(room));

        watchPartyService.leaveRoom(auth, "room-1");

        verify(watchRoomRepository, times(1)).deleteById("room-1");
    }

    @Test
    void testCloseRoom_NonHostDenied() {
        WatchRoom room = WatchRoom.builder()
                .roomId("room-1")
                .hostUserId(999L) // Different host
                .build();

        when(watchRoomRepository.findById("room-1")).thenReturn(Optional.of(room));

        APIException ex = assertThrows(APIException.class,
                () -> watchPartyService.closeRoom(auth, "room-1"));
        assertTrue(ex.getMessage().contains("Only the host"));
    }
}

