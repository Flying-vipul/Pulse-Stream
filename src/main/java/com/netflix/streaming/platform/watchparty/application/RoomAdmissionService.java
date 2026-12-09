package com.netflix.streaming.platform.watchparty.application;

import com.netflix.streaming.platform.exceptions.APIException;
import com.netflix.streaming.platform.model.Profile;
import com.netflix.streaming.platform.model.User;
import com.netflix.streaming.platform.security.AuthUtil;
import com.netflix.streaming.platform.watchparty.config.WatchPartyProperties;
import com.netflix.streaming.platform.watchparty.domain.Participant;
import com.netflix.streaming.platform.watchparty.domain.ParticipantStatus;
import com.netflix.streaming.platform.watchparty.domain.RoomStatus;
import com.netflix.streaming.platform.watchparty.domain.WatchRoom;
import com.netflix.streaming.platform.watchparty.infrastructure.WatchRoomRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.UUID;

/**
 * Enforces room capacity, account slot allocation, invitation validation,
 * and atomic participant admission.
 */
@Service
public class RoomAdmissionService {

    private static final Logger log = LoggerFactory.getLogger(RoomAdmissionService.class);

    @Autowired
    private WatchRoomRepository watchRoomRepository;

    @Autowired
    private InvitationService invitationService;

    @Autowired
    private WatchPartyAccessPolicy accessPolicy;

    @Autowired
    private AuthUtil authUtil;

    @Autowired
    private WatchPartyProperties properties;

    /**
     * Atomically validates and admits a user to an existing room.
     */
    public Participant admitParticipant(Authentication auth, WatchRoom room, Long profileId, String rawInviteToken) {
        User user = authUtil.requireAuthenticatedUser(auth);
        Profile profile = authUtil.requireOwnedProfile(profileId, auth);

        // 1. Room state checks
        if (room.getStatus() != RoomStatus.OPEN) {
            throw new APIException("This Watch Party room is closed and no longer accepting participants.");
        }

        long now = System.currentTimeMillis();
        long graceMs = properties.getReconnectGraceSeconds() * 1000L;

        // Check if host disconnect grace period expired -> closes room immediately
        if (room.isHostGraceExpired(now, graceMs)) {
            room.close(now);
            watchRoomRepository.deleteById(room.getRoomId());
            throw new APIException("This Watch Party room is closed: The host did not reconnect within the grace period.");
        }

        // Evict any reconnecting guests whose grace period has expired, freeing their slots
        room.evictExpiredGuests(now, graceMs);

        // 2. Content eligibility check
        accessPolicy.validateContentEligibility(room.getContentId(), user);

        // 3. Invitation token verification (unless host is re-entering)
        boolean isHost = room.isHost(user.getId());
        if (!isHost) {
            if (rawInviteToken == null || !invitationService.verifyToken(rawInviteToken, room.getInvitationTokenHash())) {
                throw new APIException("Invalid or expired Watch Party invitation link.");
            }
        }

        // 4. Capacity & Slot Allocation check
        // Rule: 1 PulseStream account = 1 slot. Reconnecting user restores existing slot without taking a new one.
        boolean isExistingMember = room.isAdmittedMember(user.getId());

        if (!isExistingMember && room.isFull()) {
            throw new APIException("Watch Party room is at maximum capacity (" + properties.getMaxParticipants() + " participants).");
        }

        // 5. Build/Restore Participant
        Participant participant = Participant.builder()
                .userId(user.getId())
                .profileId(profile.getId())
                .displayName(profile.getProfileName())
                .avatarUrl(profile.getAvatarUrl())
                .status(ParticipantStatus.ACTIVE)
                .isHost(isHost)
                .livekitParticipantId("lk-" + UUID.randomUUID())
                .joinedAtMs(now)
                .lastSeenAtMs(now)
                .build();

        room.admitOrReactivate(participant);

        // 6. Save updated room state back to Redis
        Duration ttl = Duration.ofHours(properties.getMaxRoomLifetimeHours());
        watchRoomRepository.save(room, ttl);

        log.info("Admitted participant user: {} (profile: {}) into room: {}. Total occupied slots: {}",
                user.getId(), profile.getId(), room.getRoomId(), room.getOccupiedSlotCount());

        return participant;
    }
}

