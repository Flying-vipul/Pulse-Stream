package com.netflix.streaming.platform.watchparty.application;

import com.netflix.streaming.platform.exceptions.APIException;
import com.netflix.streaming.platform.model.Content;
import com.netflix.streaming.platform.model.MediaType;
import com.netflix.streaming.platform.model.Profile;
import com.netflix.streaming.platform.model.User;
import com.netflix.streaming.platform.security.AuthUtil;
import com.netflix.streaming.platform.watchparty.config.WatchPartyProperties;
import com.netflix.streaming.platform.watchparty.domain.*;
import com.netflix.streaming.platform.watchparty.infrastructure.WatchRoomRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.core.Authentication;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class RoomAdmissionServiceTest {

    @InjectMocks
    private RoomAdmissionService roomAdmissionService;

    @Mock
    private WatchRoomRepository watchRoomRepository;

    @Mock
    private InvitationService invitationService;

    @Mock
    private WatchPartyAccessPolicy accessPolicy;

    @Mock
    private AuthUtil authUtil;

    @Mock
    private WatchPartyProperties properties;

    @Mock
    private Authentication auth;

    private User guestUser;
    private Profile guestProfile;
    private WatchRoom room;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);

        guestUser = new User("Bob", "bob@test.com", "pass");
        guestUser.setId(200L);
        guestUser.setActive(true);

        guestProfile = new Profile();
        guestProfile.setId(20L);
        guestProfile.setProfileName("BobProfile");

        when(authUtil.requireAuthenticatedUser(auth)).thenReturn(guestUser);
        when(authUtil.requireOwnedProfile(20L, auth)).thenReturn(guestProfile);
        when(properties.getMaxParticipants()).thenReturn(10);
        when(properties.getMaxRoomLifetimeHours()).thenReturn(4);

        room = WatchRoom.builder()
                .roomId("room-123")
                .contentId(1L)
                .hostUserId(100L)
                .status(RoomStatus.OPEN)
                .invitationTokenHash("valid-hash")
                .maxParticipants(10)
                .build();
    }

    @Test
    void testAdmitParticipant_Success() {
        when(invitationService.verifyToken("raw-token", "valid-hash")).thenReturn(true);

        Participant participant = roomAdmissionService.admitParticipant(auth, room, 20L, "raw-token");

        assertNotNull(participant);
        assertEquals(200L, participant.getUserId());
        assertEquals("BobProfile", participant.getDisplayName());
        assertEquals(ParticipantStatus.ACTIVE, participant.getStatus());
        assertEquals(1, room.getOccupiedSlotCount());
        verify(watchRoomRepository, times(1)).save(eq(room), any(Duration.class));
    }

    @Test
    void testAdmitParticipant_RejectsInvalidToken() {
        when(invitationService.verifyToken("bad-token", "valid-hash")).thenReturn(false);

        APIException ex = assertThrows(APIException.class,
                () -> roomAdmissionService.admitParticipant(auth, room, 20L, "bad-token"));
        assertTrue(ex.getMessage().contains("Invalid or expired"));
    }

    @Test
    void testAdmitParticipant_RejectsClosedRoom() {
        room.setStatus(RoomStatus.CLOSED);

        APIException ex = assertThrows(APIException.class,
                () -> roomAdmissionService.admitParticipant(auth, room, 20L, "raw-token"));
        assertTrue(ex.getMessage().contains("closed"));
    }

    @Test
    void testAdmitParticipant_RejectsWhenRoomIsFull() {
        when(invitationService.verifyToken("raw-token", "valid-hash")).thenReturn(true);

        // Fill room to 10
        for (long i = 1; i <= 10; i++) {
            room.admitOrReactivate(Participant.builder()
                    .userId(i)
                    .status(ParticipantStatus.ACTIVE)
                    .build());
        }

        assertTrue(room.isFull());

        APIException ex = assertThrows(APIException.class,
                () -> roomAdmissionService.admitParticipant(auth, room, 20L, "raw-token"));
        assertTrue(ex.getMessage().contains("maximum capacity"));
    }

    @Test
    void testAdmitParticipant_ReconnectingUserRestoresSlotWithoutConsumingNewOne() {
        when(invitationService.verifyToken("raw-token", "valid-hash")).thenReturn(true);

        // User 200 was already in room but RECONNECTING
        room.admitOrReactivate(Participant.builder()
                .userId(200L)
                .status(ParticipantStatus.RECONNECTING)
                .build());

        assertEquals(1, room.getOccupiedSlotCount());

        Participant restored = roomAdmissionService.admitParticipant(auth, room, 20L, "raw-token");

        assertEquals(ParticipantStatus.ACTIVE, restored.getStatus());
        assertEquals(1, room.getOccupiedSlotCount()); // Still 1 slot occupied!
    }
}

