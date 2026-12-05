package com.netflix.streaming.platform.watchparty.infrastructure.websocket.service;

import com.netflix.streaming.platform.model.Content;
import com.netflix.streaming.platform.repositories.ContentRepository;
import com.netflix.streaming.platform.watchparty.domain.PlaybackCommandType;
import com.netflix.streaming.platform.watchparty.domain.PlaybackState;
import com.netflix.streaming.platform.watchparty.domain.PlaybackStatus;
import com.netflix.streaming.platform.watchparty.domain.RoomStatus;
import com.netflix.streaming.platform.watchparty.domain.WatchRoom;
import com.netflix.streaming.platform.watchparty.dto.PlaybackStateDTO;
import com.netflix.streaming.platform.watchparty.infrastructure.WatchRoomRepository;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto.PlaybackCommandMessage;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto.RoomEvent;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto.RoomEventType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Service implementation for server-authoritative playback synchronization.
 */
@Service
public class PlaybackCoordinatorImpl implements PlaybackCoordinator {

    private static final Logger log = LoggerFactory.getLogger(PlaybackCoordinatorImpl.class);

    private final WatchRoomRepository watchRoomRepository;
    private final ContentRepository contentRepository;
    private final RoomEventPublisher eventPublisher;

    public PlaybackCoordinatorImpl(WatchRoomRepository watchRoomRepository,
                                  ContentRepository contentRepository,
                                  RoomEventPublisher eventPublisher) {
        this.watchRoomRepository = watchRoomRepository;
        this.contentRepository = contentRepository;
        this.eventPublisher = eventPublisher;
    }

    @Override
    public void handlePlaybackCommand(String roomId, Long userId, String username, PlaybackCommandMessage command) {
        if (command == null || command.getAction() == null) {
            eventPublisher.sendErrorToUser(username, "INVALID_COMMAND", "Command action must not be null.");
            return;
        }

        Optional<WatchRoom> roomOpt = watchRoomRepository.findById(roomId);
        if (roomOpt.isEmpty()) {
            eventPublisher.sendErrorToUser(username, "ROOM_NOT_FOUND", "Watch Party room not found.");
            return;
        }

        WatchRoom room = roomOpt.get();

        if (room.getStatus() != RoomStatus.OPEN) {
            eventPublisher.sendErrorToUser(username, "ROOM_CLOSED", "Room is closed.");
            return;
        }

        if (!room.isAdmittedMember(userId)) {
            eventPublisher.sendErrorToUser(username, "NOT_ADMITTED", "User is not an admitted member of this room.");
            return;
        }

        // Only the room host may issue PLAY, PAUSE, and SEEK
        if (!room.isHost(userId)) {
            log.warn("Non-host user {} attempted to issue command {} in room {}", userId, command.getAction(), roomId);
            eventPublisher.sendErrorToUser(username, "HOST_ONLY", "Only the host can control playback.");
            return;
        }

        // Validate non-negative position
        if (command.getPositionMs() < 0) {
            eventPublisher.sendErrorToUser(username, "INVALID_POSITION", "Playback position cannot be negative.");
            return;
        }

        // Validate position within content duration
        if (room.getContentId() != null) {
            Optional<Content> contentOpt = contentRepository.findById(room.getContentId());
            if (contentOpt.isPresent()) {
                Content content = contentOpt.get();
                if (content.getDurationMinutes() != null && content.getDurationMinutes() > 0) {
                    long maxDurationMs = content.getDurationMinutes() * 60L * 1000L;
                    if (command.getPositionMs() > maxDurationMs) {
                        eventPublisher.sendErrorToUser(username, "INVALID_POSITION",
                                "Playback position exceeds movie duration of " + maxDurationMs + " ms.");
                        return;
                    }
                }
            }
        }

        PlaybackState playbackState = room.getPlaybackState();
        if (playbackState == null) {
            playbackState = new PlaybackState();
            room.setPlaybackState(playbackState);
        }

        // Handle stale sequence numbers if client sent one
        if (command.getSequence() != null && command.getSequence() < playbackState.getSequence()) {
            log.warn("Stale sequence {} received for room {} (current sequence {})",
                    command.getSequence(), roomId, playbackState.getSequence());
            // Resync the host with current authoritative state
            eventPublisher.sendSnapshotToUser(username, roomId, PlaybackStateDTO.from(playbackState));
            return;
        }

        long now = System.currentTimeMillis();

        // Update playback rate if provided and positive
        if (command.getPlaybackRate() > 0) {
            playbackState.setPlaybackRate(command.getPlaybackRate());
        }

        // Apply authoritative state transition
        if (command.getAction() == PlaybackCommandType.PLAY) {
            playbackState.setPositionMs(command.getPositionMs());
            playbackState.setAnchorServerTimeMs(now);
            playbackState.setStatus(PlaybackStatus.PLAYING);
            playbackState.setSequence(playbackState.getSequence() + 1);
        } else if (command.getAction() == PlaybackCommandType.PAUSE) {
            playbackState.setPositionMs(command.getPositionMs());
            playbackState.setAnchorServerTimeMs(now);
            playbackState.setStatus(PlaybackStatus.PAUSED);
            playbackState.setSequence(playbackState.getSequence() + 1);
        } else if (command.getAction() == PlaybackCommandType.SEEK) {
            playbackState.seek(command.getPositionMs(), now);
        }

        // Persist updated room state to Redis
        watchRoomRepository.save(room);

        log.info("Host {} executed {} in room {}: positionMs={}, sequence={}",
                userId, command.getAction(), roomId, playbackState.getPositionMs(), playbackState.getSequence());

        // Broadcast state change event to all room participants
        PlaybackStateDTO stateDTO = PlaybackStateDTO.from(playbackState);
        eventPublisher.publishToRoom(roomId, RoomEvent.of(RoomEventType.PLAYBACK_STATE, roomId, stateDTO));
    }

    @Override
    public void handleSyncRequest(String roomId, Long userId, String username) {
        Optional<WatchRoom> roomOpt = watchRoomRepository.findById(roomId);
        if (roomOpt.isEmpty()) {
            eventPublisher.sendErrorToUser(username, "ROOM_NOT_FOUND", "Watch Party room not found.");
            return;
        }

        WatchRoom room = roomOpt.get();

        if (room.getStatus() != RoomStatus.OPEN) {
            eventPublisher.sendErrorToUser(username, "ROOM_CLOSED", "Room is closed.");
            return;
        }

        if (!room.isAdmittedMember(userId)) {
            eventPublisher.sendErrorToUser(username, "NOT_ADMITTED", "User is not an admitted member of this room.");
            return;
        }

        PlaybackState playbackState = room.getPlaybackState();
        PlaybackStateDTO stateDTO = PlaybackStateDTO.from(playbackState);

        log.debug("Delivering sync snapshot to user {} for room {}", username, roomId);
        eventPublisher.sendSnapshotToUser(username, roomId, stateDTO);
    }
}

