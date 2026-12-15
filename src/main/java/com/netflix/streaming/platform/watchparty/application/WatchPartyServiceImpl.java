package com.netflix.streaming.platform.watchparty.application;

import com.netflix.streaming.platform.exceptions.APIException;
import com.netflix.streaming.platform.exceptions.ResourceNotFoundException;
import com.netflix.streaming.platform.model.Profile;
import com.netflix.streaming.platform.model.User;
import com.netflix.streaming.platform.security.AuthUtil;
import com.netflix.streaming.platform.watchparty.config.WatchPartyProperties;
import com.netflix.streaming.platform.watchparty.domain.*;
import com.netflix.streaming.platform.watchparty.dto.*;
import com.netflix.streaming.platform.watchparty.infrastructure.WatchRoomRepository;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto.RoomEvent;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto.RoomEventType;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.service.RoomEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

@Service
public class WatchPartyServiceImpl implements WatchPartyService {

    private static final Logger log = LoggerFactory.getLogger(WatchPartyServiceImpl.class);

    @Autowired
    private WatchRoomRepository watchRoomRepository;

    @Autowired
    private InvitationService invitationService;

    @Autowired
    private RoomAdmissionService roomAdmissionService;

    @Autowired
    private WatchPartyAccessPolicy accessPolicy;

    @Autowired
    private AuthUtil authUtil;

    @Autowired
    private WatchPartyProperties properties;

    @Autowired(required = false)
    private RoomEventPublisher roomEventPublisher;

    @Autowired(required = false)
    private LiveKitCredentialService liveKitCredentialService;

    @Override
    public CreateRoomResponse createRoom(Authentication auth, CreateRoomRequest request) {
        User user = authUtil.requireAuthenticatedUser(auth);
        Profile profile = authUtil.requireOwnedProfile(request.getProfileId(), auth);

        // 1. Validate content eligibility (Movie only, active, entitled)
        accessPolicy.validateContentEligibility(request.getContentId(), user);

        // 2. Build initial room state
        long now = System.currentTimeMillis();
        String roomId = UUID.randomUUID().toString();

        WatchRoom room = WatchRoom.builder()
                .roomId(roomId)
                .contentId(request.getContentId())
                .hostUserId(user.getId())
                .status(RoomStatus.OPEN)
                .playbackState(PlaybackState.builder()
                        .status(PlaybackStatus.PAUSED)
                        .positionMs(0L)
                        .anchorServerTimeMs(now)
                        .sequence(1L)
                        .playbackRate(1.0)
                        .build())
                .createdAtMs(now)
                .maxParticipants(properties.getMaxParticipants())
                .build();

        // 3. Auto-admit host as the initial participant
        Participant hostParticipant = Participant.builder()
                .userId(user.getId())
                .profileId(profile.getId())
                .displayName(profile.getProfileName())
                .avatarUrl(profile.getAvatarUrl())
                .status(ParticipantStatus.ACTIVE)
                .isHost(true)
                .livekitParticipantId("lk-" + UUID.randomUUID())
                .joinedAtMs(now)
                .lastSeenAtMs(now)
                .build();

        room.admitOrReactivate(hostParticipant);

        // 4. Generate cryptographically secure invitation token
        String rawToken = invitationService.createAndLinkInvitation(room);

        // 5. Persist to Redis with configured max room lifetime
        Duration ttl = Duration.ofHours(properties.getMaxRoomLifetimeHours());
        try {
            watchRoomRepository.save(room, ttl);
        } catch (Exception e) {
            log.error("Failed to persist room state: {}", e.getMessage());
            throw new APIException("Watch Party storage service is temporarily unreachable.");
        }

        log.info("Created Watch Party room: {} for content: {} by host user: {}",
                roomId, request.getContentId(), user.getId());

        RoomSnapshotDTO snapshot = toSnapshot(room);

        LiveKitTokenDTO lkToken = null;
        if (liveKitCredentialService != null && liveKitCredentialService.isConfigured()) {
            try {
                lkToken = liveKitCredentialService.createAccessToken(roomId, user.getId(), profile.getProfileName());
                snapshot.setLiveKit(lkToken);
            } catch (Exception e) {
                log.warn("Failed to generate LiveKit token for host: {}", e.getMessage());
            }
        }

        return CreateRoomResponse.builder()
                .roomId(roomId)
                .contentId(room.getContentId())
                .rawInviteToken(rawToken)
                .inviteFragment("watch-party/" + roomId + "#invite=" + rawToken)
                .liveKit(lkToken)
                .room(snapshot)
                .build();
    }

    @Override
    public RoomSnapshotDTO getRoomSnapshot(Authentication auth, String roomId) {
        User user = authUtil.requireAuthenticatedUser(auth);
        WatchRoom room = findRoomOrThrow(roomId);

        // Security rule: Only admitted room members can read room snapshot
        if (!room.isAdmittedMember(user.getId())) {
            throw new APIException("Access denied: You are not an admitted member of this Watch Party room.");
        }

        RoomSnapshotDTO snapshot = toSnapshot(room);
        if (liveKitCredentialService != null && liveKitCredentialService.isConfigured()) {
            try {
                Participant p = room.getParticipants().get(user.getId());
                String name = (p != null && p.getDisplayName() != null) ? p.getDisplayName() : user.getName();
                LiveKitTokenDTO lkToken = liveKitCredentialService.createAccessToken(roomId, user.getId(), name);
                snapshot.setLiveKit(lkToken);
            } catch (Exception e) {
                log.warn("Failed to generate LiveKit token for snapshot: {}", e.getMessage());
            }
        }

        return snapshot;
    }

    @Override
    public RoomSnapshotDTO joinRoom(Authentication auth, String roomId, JoinRoomRequest request) {
        WatchRoom room = findRoomOrThrow(roomId);
        roomAdmissionService.admitParticipant(auth, room, request.getProfileId(), request.getInviteToken());
        User user = authUtil.requireAuthenticatedUser(auth);
        if (roomEventPublisher != null) {
            Participant p = room.getParticipants().get(user.getId());
            if (p != null) {
                roomEventPublisher.publishToRoom(roomId,
                        RoomEvent.of(RoomEventType.PARTICIPANT_JOINED, roomId, ParticipantDTO.from(p)));
            }
        }

        RoomSnapshotDTO snapshot = toSnapshot(room);
        if (liveKitCredentialService != null && liveKitCredentialService.isConfigured()) {
            try {
                Profile profile = authUtil.requireOwnedProfile(request.getProfileId(), auth);
                LiveKitTokenDTO lkToken = liveKitCredentialService.createAccessToken(roomId, user.getId(), profile.getProfileName());
                snapshot.setLiveKit(lkToken);
            } catch (Exception e) {
                log.warn("Failed to generate LiveKit token for joining guest: {}", e.getMessage());
            }
        }

        return snapshot;
    }

    @Override
    public void leaveRoom(Authentication auth, String roomId) {
        User user = authUtil.requireAuthenticatedUser(auth);
        WatchRoom room = findRoomOrThrow(roomId);

        long now = System.currentTimeMillis();

        if (room.isHost(user.getId())) {
            // Intentional host leave closes the room immediately
            log.info("Host user: {} intentionally left room: {}. Closing room immediately.", user.getId(), roomId);
            room.close(now);
            watchRoomRepository.deleteById(roomId);
            if (roomEventPublisher != null) {
                roomEventPublisher.publishToRoom(roomId,
                        RoomEvent.of(RoomEventType.ROOM_CLOSED, roomId, "Host left room"));
            }
        } else {
            // Guest leaves: release slot
            log.info("Guest user: {} left room: {}", user.getId(), roomId);
            room.markLeft(user.getId());

            // If no participants remain, clean up room
            if (!room.hasRemainingParticipants()) {
                log.info("All participants have left room: {}. Cleaning up room.", roomId);
                room.close(now);
                watchRoomRepository.deleteById(roomId);
                if (roomEventPublisher != null) {
                    roomEventPublisher.publishToRoom(roomId,
                            RoomEvent.of(RoomEventType.ROOM_CLOSED, roomId, "All participants left"));
                }
            } else {
                Duration ttl = Duration.ofHours(properties.getMaxRoomLifetimeHours());
                watchRoomRepository.save(room, ttl);
                if (roomEventPublisher != null) {
                    roomEventPublisher.publishToRoom(roomId,
                            RoomEvent.of(RoomEventType.PARTICIPANT_LEFT, roomId, user.getId()));
                }
            }
        }
    }

    @Override
    public void closeRoom(Authentication auth, String roomId) {
        User user = authUtil.requireAuthenticatedUser(auth);
        WatchRoom room = findRoomOrThrow(roomId);

        // Security rule: Only the authoritative host can close the room
        if (!room.isHost(user.getId())) {
            throw new APIException("Access denied: Only the host can close the Watch Party room.");
        }

        log.info("Host user: {} explicitly closed room: {}", user.getId(), roomId);
        room.close(System.currentTimeMillis());
        watchRoomRepository.deleteById(roomId);
        if (roomEventPublisher != null) {
            roomEventPublisher.publishToRoom(roomId,
                    RoomEvent.of(RoomEventType.ROOM_CLOSED, roomId, "Room closed by host"));
        }
    }

    @Override
    public RotateInviteResponse rotateInvitation(Authentication auth, String roomId) {
        User user = authUtil.requireAuthenticatedUser(auth);
        WatchRoom room = findRoomOrThrow(roomId);

        // Security rule: Only the authoritative host can rotate invitations
        if (!room.isHost(user.getId())) {
            throw new APIException("Access denied: Only the host can rotate the invitation link.");
        }

        String newRawToken = invitationService.rotateInvitation(room);

        Duration ttl = Duration.ofHours(properties.getMaxRoomLifetimeHours());
        watchRoomRepository.save(room, ttl);

        log.info("Host rotated invitation token for room: {}", roomId);

        return RotateInviteResponse.builder()
                .roomId(roomId)
                .rawInviteToken(newRawToken)
                .inviteFragment("watch-party/" + roomId + "#invite=" + newRawToken)
                .build();
    }

    private WatchRoom findRoomOrThrow(String roomId) {
        if (roomId == null || roomId.isBlank()) {
            throw new APIException("Room ID is required.");
        }
        WatchRoom room = watchRoomRepository.findById(roomId)
                .orElseThrow(() -> new ResourceNotFoundException("WatchPartyRoom", "id", roomId));

        long now = System.currentTimeMillis();
        long graceMs = properties.getReconnectGraceSeconds() * 1000L;
        if (room.getStatus() == RoomStatus.OPEN && room.isHostGraceExpired(now, graceMs)) {
            log.info("Host grace period expired for room {}. Closing room immediately.", roomId);
            room.close(now);
            watchRoomRepository.deleteById(roomId);
            if (roomEventPublisher != null) {
                roomEventPublisher.publishToRoom(roomId,
                        RoomEvent.of(RoomEventType.ROOM_CLOSED, roomId, "Host grace period expired"));
            }
            throw new APIException("This Watch Party room is closed: The host did not reconnect within the grace period.");
        }

        if (room.getStatus() == RoomStatus.OPEN && room.evictExpiredGuests(now, graceMs)) {
            watchRoomRepository.save(room);
        }

        return room;
    }

    private RoomSnapshotDTO toSnapshot(WatchRoom room) {
        long serverNow = System.currentTimeMillis();
        PlaybackState ps = room.getPlaybackState() != null ? room.getPlaybackState() : new PlaybackState();

        PlaybackStateDTO psDTO = PlaybackStateDTO.builder()
                .status(ps.getStatus())
                .positionMs(ps.getPositionMs())
                .anchorServerTimeMs(ps.getAnchorServerTimeMs())
                .sequence(ps.getSequence())
                .playbackRate(ps.getPlaybackRate())
                .calculatedPositionMs(ps.calculateExpectedPositionMs(serverNow))
                .build();

        List<ParticipantDTO> participantDTOs = room.getParticipants().values().stream()
                .filter(p -> p.getStatus() != ParticipantStatus.LEFT)
                .map(p -> ParticipantDTO.builder()
                        .userId(p.getUserId())
                        .profileId(p.getProfileId())
                        .displayName(p.getDisplayName())
                        .avatarUrl(p.getAvatarUrl())
                        .status(p.getStatus())
                        .isHost(p.isHost())
                        .joinedAtMs(p.getJoinedAtMs())
                        .build())
                .toList();

        return RoomSnapshotDTO.builder()
                .roomId(room.getRoomId())
                .contentId(room.getContentId())
                .status(room.getStatus())
                .hostUserId(room.getHostUserId())
                .playbackState(psDTO)
                .participants(participantDTOs)
                .participantCount(participantDTOs.size())
                .maxParticipants(room.getMaxParticipants())
                .serverTimeMs(serverNow)
                .createdAtMs(room.getCreatedAtMs())
                .build();
    }
}

