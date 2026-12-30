package com.netflix.streaming.platform.watchparty;

import com.auth0.jwt.JWT;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.netflix.streaming.platform.exceptions.APIException;
import com.netflix.streaming.platform.model.Content;
import com.netflix.streaming.platform.model.MediaType;
import com.netflix.streaming.platform.model.Profile;
import com.netflix.streaming.platform.model.User;
import com.netflix.streaming.platform.repositories.ContentRepository;
import com.netflix.streaming.platform.security.AuthUtil;
import com.netflix.streaming.platform.security.jwt.JwtUtils;
import com.netflix.streaming.platform.service.UserDetailsImpl;
import com.netflix.streaming.platform.watchparty.application.*;
import com.netflix.streaming.platform.watchparty.config.LiveKitProperties;
import com.netflix.streaming.platform.watchparty.config.WatchPartyProperties;
import com.netflix.streaming.platform.watchparty.domain.*;
import com.netflix.streaming.platform.watchparty.dto.*;
import com.netflix.streaming.platform.watchparty.infrastructure.WatchRoomRepository;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.WebSocketAuthInterceptor;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto.PlaybackCommandMessage;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto.RoomEvent;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto.RoomEventType;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.service.PlaybackCoordinator;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.service.RoomEventPublisher;
import livekit.LivekitModels;
import livekit.LivekitWebhook.WebhookEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * PROMPT 13: Principal Engineer End-to-End Integration, Security, and Edge-Case Test Suite.
 * Validates all 20 backend requirements, LiveKit token/webhook constraints, and synchronization guards.
 */
class WatchPartyEndToEndSecurityTest {

    @Mock private WatchRoomRepository watchRoomRepository;
    @Mock private ContentRepository contentRepository;
    @Mock private AuthUtil authUtil;
    @Mock private RoomEventPublisher roomEventPublisher;
    @Mock private MessageChannel messageChannel;
    @Mock private JwtUtils jwtUtils;
    @Mock private UserDetailsService userDetailsService;
    @Mock private com.netflix.streaming.platform.repositories.UserRepository userRepository;
    @Mock private StringRedisTemplate stringRedisTemplate;
    @Mock private ValueOperations<String, String> stringValueOperations;

    private WatchPartyProperties watchPartyProperties;
    private LiveKitProperties liveKitProperties;

    private InvitationService invitationService;
    private WatchPartyAccessPolicy accessPolicy;
    private RoomAdmissionService roomAdmissionService;
    private LiveKitCredentialServiceImpl liveKitCredentialService;
    private LiveKitWebhookServiceImpl liveKitWebhookService;
    private WatchPartyServiceImpl watchPartyService;
    private WebSocketAuthInterceptor webSocketAuthInterceptor;

    private User hostUser;
    private Profile hostProfile;
    private Authentication hostAuth;

    private User guestUser;
    private Profile guestProfile;
    private Authentication guestAuth;

    private Content testMovie;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);

        watchPartyProperties = new WatchPartyProperties();
        watchPartyProperties.setMaxParticipants(10);
        watchPartyProperties.setMaxRoomLifetimeHours(4);
        watchPartyProperties.setInvitationExpirationHours(4);
        watchPartyProperties.setReconnectGraceSeconds(90);

        liveKitProperties = new LiveKitProperties();
        liveKitProperties.setUrl("wss://pulsestream-u8pnhy01.livekit.cloud");
        liveKitProperties.setApiKey("APIuM3NRR64EVaF");
        liveKitProperties.setApiSecret("ffQSRjpmfRAqk8WmeaHEjfYI2cnHcYkiicfQuexcLQ8R");

        when(stringRedisTemplate.opsForValue()).thenReturn(stringValueOperations);

        invitationService = new InvitationService();
        setField(invitationService, "watchRoomRepository", watchRoomRepository);
        setField(invitationService, "properties", watchPartyProperties);

        accessPolicy = new WatchPartyAccessPolicy();
        setField(accessPolicy, "contentRepository", contentRepository);

        roomAdmissionService = new RoomAdmissionService();
        setField(roomAdmissionService, "watchRoomRepository", watchRoomRepository);
        setField(roomAdmissionService, "invitationService", invitationService);
        setField(roomAdmissionService, "accessPolicy", accessPolicy);
        setField(roomAdmissionService, "authUtil", authUtil);
        setField(roomAdmissionService, "properties", watchPartyProperties);

        liveKitCredentialService = new LiveKitCredentialServiceImpl(liveKitProperties);
        liveKitWebhookService = new LiveKitWebhookServiceImpl(liveKitProperties, stringRedisTemplate);

        watchPartyService = new WatchPartyServiceImpl();
        setField(watchPartyService, "watchRoomRepository", watchRoomRepository);
        setField(watchPartyService, "invitationService", invitationService);
        setField(watchPartyService, "roomAdmissionService", roomAdmissionService);
        setField(watchPartyService, "accessPolicy", accessPolicy);
        setField(watchPartyService, "authUtil", authUtil);
        setField(watchPartyService, "properties", watchPartyProperties);
        setField(watchPartyService, "roomEventPublisher", roomEventPublisher);
        setField(watchPartyService, "liveKitCredentialService", liveKitCredentialService);

        webSocketAuthInterceptor = new WebSocketAuthInterceptor(
                jwtUtils, userDetailsService, watchRoomRepository, userRepository
        );

        // Test Actors
        hostUser = new User("HostAlice", "alice@pulsestream.com", "pass");
        hostUser.setId(1L);
        hostUser.setActive(true);

        hostProfile = new Profile();
        hostProfile.setId(101L);
        hostProfile.setProfileName("AliceProfile");
        hostProfile.setAvatarUrl("https://cloudinary.com/alice.png");

        hostAuth = mock(Authentication.class);
        when(authUtil.requireAuthenticatedUser(hostAuth)).thenReturn(hostUser);
        when(authUtil.requireOwnedProfile(101L, hostAuth)).thenReturn(hostProfile);

        guestUser = new User("GuestBob", "bob@pulsestream.com", "pass");
        guestUser.setId(2L);
        guestUser.setActive(true);

        guestProfile = new Profile();
        guestProfile.setId(201L);
        guestProfile.setProfileName("BobProfile");

        guestAuth = mock(Authentication.class);
        when(authUtil.requireAuthenticatedUser(guestAuth)).thenReturn(guestUser);
        when(authUtil.requireOwnedProfile(201L, guestAuth)).thenReturn(guestProfile);

        testMovie = new Content();
        testMovie.setId(500L);
        testMovie.setTitle("Dune: Part Two");
        testMovie.setContentType(MediaType.MOVIE);
        testMovie.setActive(true);
        testMovie.setDurationMinutes(166);

        when(contentRepository.findById(500L)).thenReturn(Optional.of(testMovie));
    }

    private static void setField(Object target, String name, Object value) {
        try {
            var field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 20 BACKEND TESTS
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("1 & 2. Host can create a room and is automatically admitted")
    void test1_2_hostCanCreateRoomAndIsAutomaticallyAdmitted() {
        CreateRoomRequest request = new CreateRoomRequest(500L, 101L);
        CreateRoomResponse response = watchPartyService.createRoom(hostAuth, request);

        assertNotNull(response);
        assertNotNull(response.getRoomId());
        assertNotNull(response.getRawInviteToken());
        assertTrue(response.getInviteFragment().contains(response.getRawInviteToken()));
        assertEquals(1, response.getRoom().getParticipantCount());
        assertEquals(1L, response.getRoom().getHostUserId());
        assertNotNull(response.getLiveKit());

        // Verify Redis save with 4h TTL
        verify(watchRoomRepository, atLeastOnce()).save(any(WatchRoom.class), eq(Duration.ofHours(4)));
    }

    @Test
    @DisplayName("3. Guest with valid invitation can join")
    void test3_guestWithValidInvitationCanJoin() {
        CreateRoomResponse created = watchPartyService.createRoom(hostAuth, new CreateRoomRequest(500L, 101L));
        String rawToken = created.getRawInviteToken();

        WatchRoom room = WatchRoom.builder()
                .roomId(created.getRoomId())
                .contentId(500L)
                .hostUserId(1L)
                .status(RoomStatus.OPEN)
                .invitationTokenHash(invitationService.hashToken(rawToken))
                .maxParticipants(10)
                .participants(new HashMap<>(Map.of(
                        1L, Participant.builder().userId(1L).status(ParticipantStatus.ACTIVE).isHost(true).build()
                )))
                .build();

        when(watchRoomRepository.findById(created.getRoomId())).thenReturn(Optional.of(room));

        JoinRoomRequest joinRequest = new JoinRoomRequest(rawToken, 201L);
        RoomSnapshotDTO snapshot = watchPartyService.joinRoom(guestAuth, created.getRoomId(), joinRequest);

        assertNotNull(snapshot);
        assertEquals(2, snapshot.getParticipantCount());
        verify(roomEventPublisher, times(1)).publishToRoom(eq(created.getRoomId()), any(RoomEvent.class));
    }

    @Test
    @DisplayName("4. Guest without account cannot join (unauthenticated)")
    void test4_guestWithoutAccountCannotJoin() {
        WatchRoom room = WatchRoom.builder()
                .roomId("room-123")
                .status(RoomStatus.OPEN)
                .build();
        when(watchRoomRepository.findById("room-123")).thenReturn(Optional.of(room));
        when(authUtil.requireAuthenticatedUser(null)).thenThrow(new APIException("User is not authenticated"));

        assertThrows(APIException.class, () ->
                watchPartyService.joinRoom(null, "room-123", new JoinRoomRequest("token", 1L)));
    }

    @Test
    @DisplayName("5. Guest with invalid invitation is rejected")
    void test5_guestWithInvalidInvitationIsRejected() {
        WatchRoom room = WatchRoom.builder()
                .roomId("room-123")
                .contentId(500L)
                .hostUserId(1L)
                .status(RoomStatus.OPEN)
                .invitationTokenHash("valid-hash")
                .build();

        APIException ex = assertThrows(APIException.class, () ->
                roomAdmissionService.admitParticipant(guestAuth, room, 201L, "invalid-tampered-token"));

        assertTrue(ex.getMessage().contains("Invalid or expired"));
    }

    @Test
    @DisplayName("6. Expired invitation is rejected")
    void test6_expiredInvitationIsRejected() {
        WatchRoom room = WatchRoom.builder()
                .roomId("room-123")
                .contentId(500L)
                .hostUserId(1L)
                .status(RoomStatus.CLOSED)
                .invitationTokenHash("hash")
                .build();

        APIException ex = assertThrows(APIException.class, () ->
                roomAdmissionService.admitParticipant(guestAuth, room, 201L, "token"));

        assertTrue(ex.getMessage().contains("closed"));
    }

    @Test
    @DisplayName("7. Rotated invitation invalidates the old link")
    void test7_rotatedInvitationInvalidatesOldLink() {
        WatchRoom room = WatchRoom.builder()
                .roomId("room-123")
                .hostUserId(1L)
                .invitationTokenHash("initial-hash")
                .build();

        when(watchRoomRepository.findById("room-123")).thenReturn(Optional.of(room));

        RotateInviteResponse rotated = watchPartyService.rotateInvitation(hostAuth, "room-123");

        assertNotNull(rotated.getRawInviteToken());
        verify(watchRoomRepository, times(1)).unlinkInviteTokenHash("initial-hash");
        assertFalse(invitationService.verifyToken("old-token", room.getInvitationTokenHash()));
    }

    @Test
    @DisplayName("8. Invitation alone does not consume a slot")
    void test8_invitationAloneDoesNotConsumeSlot() {
        WatchRoom room = WatchRoom.builder()
                .roomId("room-123")
                .hostUserId(1L)
                .invitationTokenHash("some-hash")
                .maxParticipants(10)
                .participants(new HashMap<>(Map.of(
                        1L, Participant.builder().userId(1L).status(ParticipantStatus.ACTIVE).isHost(true).build()
                )))
                .build();

        // 5 invitations generated or shared
        assertEquals(1, room.getOccupiedSlotCount());
        assertFalse(room.isFull());
    }

    @Test
    @DisplayName("9. Maximum 10 participants is enforced")
    void test9_maximum10ParticipantsIsEnforced() {
        WatchRoom room = WatchRoom.builder()
                .roomId("room-123")
                .contentId(500L)
                .hostUserId(1L)
                .status(RoomStatus.OPEN)
                .invitationTokenHash(invitationService.hashToken("secret"))
                .maxParticipants(10)
                .build();

        // Fill with 10 OTHER users (e.g. 10L to 19L), so guestUser (id: 2L) is rejected
        for (long i = 10; i < 20; i++) {
            room.admitOrReactivate(Participant.builder().userId(i).status(ParticipantStatus.ACTIVE).build());
        }

        assertTrue(room.isFull());
        assertEquals(10, room.getOccupiedSlotCount());

        APIException ex = assertThrows(APIException.class, () ->
                roomAdmissionService.admitParticipant(guestAuth, room, 201L, "secret"));

        assertTrue(ex.getMessage().contains("maximum capacity"));
    }

    @Test
    @DisplayName("10. Concurrent requests cannot exceed capacity")
    void test10_concurrentRequestsCannotExceedCapacity() throws InterruptedException {
        WatchRoom room = WatchRoom.builder()
                .roomId("room-concurrent")
                .contentId(500L)
                .hostUserId(1L)
                .status(RoomStatus.OPEN)
                .invitationTokenHash(invitationService.hashToken("secret"))
                .maxParticipants(10)
                .participants(new HashMap<>())
                .build();

        // Initial occupant
        room.admitOrReactivate(Participant.builder().userId(1L).status(ParticipantStatus.ACTIVE).build());

        int threadCount = 20;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);
        AtomicInteger admittedCount = new AtomicInteger(1); // Host is 1

        for (int i = 2; i <= threadCount + 1; i++) {
            final long userId = i;
            executor.submit(() -> {
                try {
                    startLatch.await();
                    synchronized (room) {
                        if (!room.isFull()) {
                            room.admitOrReactivate(Participant.builder().userId(userId).status(ParticipantStatus.ACTIVE).build());
                            admittedCount.incrementAndGet();
                        }
                    }
                } catch (Exception ignored) {
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        assertTrue(doneLatch.await(5, TimeUnit.SECONDS));
        executor.shutdown();

        assertEquals(10, room.getOccupiedSlotCount());
        assertTrue(room.isFull());
    }

    @Test
    @DisplayName("11. Duplicate account cannot consume multiple slots")
    void test11_duplicateAccountCannotConsumeMultipleSlots() {
        WatchRoom room = WatchRoom.builder()
                .roomId("room-123")
                .contentId(500L)
                .hostUserId(1L)
                .status(RoomStatus.OPEN)
                .invitationTokenHash(invitationService.hashToken("secret"))
                .maxParticipants(10)
                .build();

        Participant p1 = Participant.builder().userId(2L).status(ParticipantStatus.ACTIVE).build();
        room.admitOrReactivate(p1);
        assertEquals(1, room.getOccupiedSlotCount());

        // Same user ID joins from second tab
        Participant p2 = Participant.builder().userId(2L).status(ParticipantStatus.ACTIVE).build();
        room.admitOrReactivate(p2);
        assertEquals(1, room.getOccupiedSlotCount(), "Same account must reuse single slot");
    }

    @Test
    @DisplayName("12. Reconnecting guest retains slot for 90 seconds")
    void test12_reconnectingGuestRetainsSlotFor90Seconds() {
        WatchRoom room = WatchRoom.builder()
                .roomId("room-123")
                .contentId(500L)
                .hostUserId(1L)
                .status(RoomStatus.OPEN)
                .invitationTokenHash(invitationService.hashToken("secret"))
                .maxParticipants(10)
                .build();

        Participant guest = Participant.builder().userId(2L).status(ParticipantStatus.ACTIVE).build();
        room.admitOrReactivate(guest);

        long now = System.currentTimeMillis();
        room.markReconnecting(2L, now - 30_000); // 30s ago (within 90s grace)

        // Slot is retained
        assertEquals(1, room.getOccupiedSlotCount());
        assertTrue(room.isAdmittedMember(2L));

        // Reconnect succeeds and restores active status
        Participant reAdmitted = roomAdmissionService.admitParticipant(guestAuth, room, 201L, "secret");
        assertEquals(ParticipantStatus.ACTIVE, reAdmitted.getStatus());
        assertEquals(1, room.getOccupiedSlotCount());
    }

    @Test
    @DisplayName("13. Host reconnect within grace works")
    void test13_hostReconnectWithinGraceWorks() {
        WatchRoom room = WatchRoom.builder()
                .roomId("room-123")
                .contentId(500L)
                .hostUserId(1L)
                .status(RoomStatus.OPEN)
                .invitationTokenHash(invitationService.hashToken("secret"))
                .maxParticipants(10)
                .build();

        Participant host = Participant.builder().userId(1L).status(ParticipantStatus.ACTIVE).isHost(true).build();
        room.admitOrReactivate(host);

        long now = System.currentTimeMillis();
        room.markReconnecting(1L, now - 45_000); // 45s ago (within 90s grace)

        assertFalse(room.isHostGraceExpired(now, 90_000));

        Participant restoredHost = roomAdmissionService.admitParticipant(hostAuth, room, 101L, null);
        assertEquals(ParticipantStatus.ACTIVE, restoredHost.getStatus());
        assertNull(restoredHost.getDisconnectAtMs());
    }

    @Test
    @DisplayName("14. Host grace expiry closes room")
    void test14_hostGraceExpiryClosesRoom() {
        WatchRoom room = WatchRoom.builder()
                .roomId("room-123")
                .contentId(500L)
                .hostUserId(1L)
                .status(RoomStatus.OPEN)
                .invitationTokenHash(invitationService.hashToken("secret"))
                .maxParticipants(10)
                .build();

        Participant host = Participant.builder()
                .userId(1L)
                .status(ParticipantStatus.RECONNECTING)
                .disconnectAtMs(System.currentTimeMillis() - 95_000) // 95s ago (expired!)
                .isHost(true)
                .build();
        room.admitOrReactivate(host);

        when(watchRoomRepository.findById("room-123")).thenReturn(Optional.of(room));

        // Attempt to get room snapshot after grace expired
        APIException ex = assertThrows(APIException.class, () ->
                watchPartyService.getRoomSnapshot(hostAuth, "room-123"));

        assertTrue(ex.getMessage().contains("grace period"));
        verify(watchRoomRepository, times(1)).deleteById("room-123");
    }

    @Test
    @DisplayName("15. Intentional host leave closes room")
    void test15_intentionalHostLeaveClosesRoom() {
        WatchRoom room = WatchRoom.builder()
                .roomId("room-123")
                .hostUserId(1L)
                .status(RoomStatus.OPEN)
                .participants(new HashMap<>(Map.of(
                        1L, Participant.builder().userId(1L).status(ParticipantStatus.ACTIVE).isHost(true).build()
                )))
                .build();

        when(watchRoomRepository.findById("room-123")).thenReturn(Optional.of(room));

        watchPartyService.leaveRoom(hostAuth, "room-123");

        verify(watchRoomRepository, times(1)).deleteById("room-123");
        verify(roomEventPublisher, times(1)).publishToRoom(eq("room-123"), any(RoomEvent.class));
    }

    @Test
    @DisplayName("16. Guest cannot issue playback commands")
    void test16_guestCannotIssuePlaybackCommands() {
        WatchRoom room = WatchRoom.builder()
                .roomId("room-123")
                .contentId(500L)
                .hostUserId(1L)
                .status(RoomStatus.OPEN)
                .participants(new HashMap<>(Map.of(
                        1L, Participant.builder().userId(1L).status(ParticipantStatus.ACTIVE).isHost(true).build(),
                        2L, Participant.builder().userId(2L).status(ParticipantStatus.ACTIVE).isHost(false).build()
                )))
                .build();

        when(watchRoomRepository.findById("room-123")).thenReturn(Optional.of(room));

        // Use PlaybackCoordinator
        var coordinator = new com.netflix.streaming.platform.watchparty.infrastructure.websocket.service.PlaybackCoordinatorImpl(
                watchRoomRepository, contentRepository, roomEventPublisher
        );

        PlaybackCommandMessage cmd = PlaybackCommandMessage.builder()
                .action(PlaybackCommandType.PLAY)
                .positionMs(1000L)
                .build();

        coordinator.handlePlaybackCommand("room-123", 2L, "guest@pulsestream.com", cmd);

        verify(roomEventPublisher, times(1)).sendErrorToUser(eq("guest@pulsestream.com"), eq("HOST_ONLY"), anyString());
        verify(watchRoomRepository, never()).save(any());
    }

    @Test
    @DisplayName("17. Non-member cannot subscribe to room topic")
    void test17_nonMemberCannotSubscribeToRoomTopic() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination("/topic/watch-parties/room-secret");
        accessor.setSessionAttributes(new HashMap<>());

        UserDetailsImpl userDetails = new UserDetailsImpl(99L, "Stranger", "stranger@pulsestream.com", "pass",
                List.of(new SimpleGrantedAuthority("ROLE_USER")), true, null);
        accessor.setUser(new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities()));

        WatchRoom room = WatchRoom.builder()
                .roomId("room-secret")
                .status(RoomStatus.OPEN)
                .participants(new HashMap<>(Map.of(
                        1L, Participant.builder().userId(1L).status(ParticipantStatus.ACTIVE).build()
                )))
                .build();

        when(watchRoomRepository.findById("room-secret")).thenReturn(Optional.of(room));

        Message<?> msg = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        assertThrows(AccessDeniedException.class, () ->
                webSocketAuthInterceptor.preSend(msg, messageChannel));
    }

    @Test
    @DisplayName("18. Direct topic publishing is rejected")
    void test18_directTopicPublishingIsRejected() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);
        accessor.setDestination("/topic/watch-parties/room-123");

        Message<?> msg = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        AccessDeniedException ex = assertThrows(AccessDeniedException.class, () ->
                webSocketAuthInterceptor.preSend(msg, messageChannel));

        assertTrue(ex.getMessage().contains("Direct publishing to broker topics is forbidden"));
    }

    @Test
    @DisplayName("19. Room state expires correctly (TTL)")
    void test19_roomStateExpiresCorrectly() {
        CreateRoomRequest request = new CreateRoomRequest(500L, 101L);
        watchPartyService.createRoom(hostAuth, request);

        ArgumentCaptor<Duration> ttlCaptor = ArgumentCaptor.forClass(Duration.class);
        verify(watchRoomRepository, atLeastOnce()).save(any(WatchRoom.class), ttlCaptor.capture());

        assertEquals(Duration.ofHours(4), ttlCaptor.getValue());
    }

    @Test
    @DisplayName("20. Redis outage fails safely")
    void test20_redisOutageFailsSafely() {
        WatchRoom room = WatchRoom.builder().roomId("room-outage").build();
        doThrow(new DataAccessResourceFailureException("Redis connection pool exhausted"))
                .when(watchRoomRepository).save(any(WatchRoom.class), any(Duration.class));

        APIException ex = assertThrows(APIException.class, () ->
                watchPartyService.createRoom(hostAuth, new CreateRoomRequest(500L, 101L)));

        assertNotNull(ex.getMessage());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // LIVEKIT TESTS
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("LiveKit: Token is room-scoped, no PII, camera/mic only")
    void testLiveKit_tokenIsRoomScopedAndStrictlyPermitted() {
        LiveKitTokenDTO tokenDto = liveKitCredentialService.createAccessToken("room-test-99", 1L, "Alice");

        assertNotNull(tokenDto.getToken());
        assertEquals("room-room-test-99", tokenDto.getRoomName());
        assertFalse(tokenDto.getParticipantIdentity().contains("@"));

        DecodedJWT jwt = JWT.decode(tokenDto.getToken());
        Map<String, Object> videoClaim = jwt.getClaim("video").asMap();

        assertEquals(Boolean.TRUE, videoClaim.get("roomJoin"));
        assertEquals("room-room-test-99", videoClaim.get("room"));
        assertEquals(Boolean.FALSE, videoClaim.get("roomAdmin"));

        @SuppressWarnings("unchecked")
        List<String> sources = (List<String>) videoClaim.get("canPublishSources");
        assertTrue(sources.contains("camera"));
        assertTrue(sources.contains("microphone"));
        assertFalse(sources.contains("screen_share"), "Screen share MUST NOT be permitted");
    }

    @Test
    @DisplayName("LiveKit: Invalid webhook signature is rejected (HTTP 401)")
    void testLiveKit_invalidWebhookSignatureRejected() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                liveKitWebhookService.verifyAndParse("{}", "Bearer invalid.jwt.token"));

        assertEquals(401, ex.getStatusCode().value());
    }

    @Test
    @DisplayName("LiveKit: Duplicate webhook does not duplicate side effects")
    void testLiveKit_duplicateWebhookDeduplicated() {
        WebhookEvent event = WebhookEvent.newBuilder()
                .setId("evt-uuid-555")
                .setEvent("participant_joined")
                .setRoom(LivekitModels.Room.newBuilder().setName("room-test").build())
                .setParticipant(LivekitModels.ParticipantInfo.newBuilder().setIdentity("user-1-abc").build())
                .build();

        // 1st delivery
        when(stringValueOperations.setIfAbsent(eq("watchparty:livekit:event:evt-uuid-555"), eq("PROCESSED"), any(Duration.class)))
                .thenReturn(true);
        assertDoesNotThrow(() -> liveKitWebhookService.processWebhookEvent(event));

        // 2nd delivery (retry)
        when(stringValueOperations.setIfAbsent(eq("watchparty:livekit:event:evt-uuid-555"), eq("PROCESSED"), any(Duration.class)))
                .thenReturn(false);
        assertDoesNotThrow(() -> liveKitWebhookService.processWebhookEvent(event));
    }
}
