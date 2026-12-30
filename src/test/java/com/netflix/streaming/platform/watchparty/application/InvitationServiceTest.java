package com.netflix.streaming.platform.watchparty.application;

import com.netflix.streaming.platform.watchparty.config.WatchPartyProperties;
import com.netflix.streaming.platform.watchparty.domain.WatchRoom;
import com.netflix.streaming.platform.watchparty.infrastructure.WatchRoomRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class InvitationServiceTest {

    @InjectMocks
    private InvitationService invitationService;

    @Mock
    private WatchRoomRepository watchRoomRepository;

    @Mock
    private WatchPartyProperties properties;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(properties.getInvitationExpirationHours()).thenReturn(4);
    }

    @Test
    void testGenerateRawToken_HasExpectedLengthAndEntropy() {
        String token1 = invitationService.generateRawToken();
        String token2 = invitationService.generateRawToken();

        assertNotNull(token1);
        assertNotNull(token2);
        assertNotEquals(token1, token2);
        // Base64URL encoding of 32 bytes without padding is exactly 43 chars
        assertEquals(43, token1.length());
    }

    @Test
    void testHashToken_ProducesConsistentSha256Hex() {
        String raw = "sample-test-token-123";
        String hash1 = invitationService.hashToken(raw);
        String hash2 = invitationService.hashToken(raw);

        assertEquals(hash1, hash2);
        assertEquals(64, hash1.length()); // 256 bits = 64 hex characters
    }

    @Test
    void testVerifyToken_MatchesValidAndRejectsInvalid() {
        String raw = invitationService.generateRawToken();
        String hash = invitationService.hashToken(raw);

        assertTrue(invitationService.verifyToken(raw, hash));
        assertFalse(invitationService.verifyToken("tampered-token", hash));
        assertFalse(invitationService.verifyToken(null, hash));
        assertFalse(invitationService.verifyToken(raw, null));
    }

    @Test
    void testCreateAndLinkInvitation_SetsHashAndLinksRepository() {
        WatchRoom room = WatchRoom.builder().roomId("room-100").build();

        String rawToken = invitationService.createAndLinkInvitation(room);

        assertNotNull(rawToken);
        assertNotNull(room.getInvitationTokenHash());
        verify(watchRoomRepository, times(1)).linkInviteTokenHash(eq(room.getInvitationTokenHash()), eq("room-100"), any(Duration.class));
    }

    @Test
    void testRotateInvitation_UnlinksOldAndLinksNew() {
        WatchRoom room = WatchRoom.builder()
                .roomId("room-200")
                .invitationTokenHash("old-hash-abc")
                .build();

        String newRaw = invitationService.rotateInvitation(room);

        assertNotNull(newRaw);
        assertNotEquals("old-hash-abc", room.getInvitationTokenHash());
        verify(watchRoomRepository, times(1)).unlinkInviteTokenHash("old-hash-abc");
        verify(watchRoomRepository, times(1)).linkInviteTokenHash(eq(room.getInvitationTokenHash()), eq("room-200"), any(Duration.class));
    }
}

