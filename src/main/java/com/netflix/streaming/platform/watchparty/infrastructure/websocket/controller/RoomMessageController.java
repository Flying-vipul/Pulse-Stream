package com.netflix.streaming.platform.watchparty.infrastructure.websocket.controller;

import com.netflix.streaming.platform.model.User;
import com.netflix.streaming.platform.security.AuthUtil;
import com.netflix.streaming.platform.service.UserDetailsImpl;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto.PlaybackCommandMessage;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.service.PlaybackCoordinator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;

import java.security.Principal;

/**
 * STOMP message controller handling inbound application commands from /app destinations.
 */
@Controller
public class RoomMessageController {

    private static final Logger log = LoggerFactory.getLogger(RoomMessageController.class);

    private final PlaybackCoordinator playbackCoordinator;
    private final AuthUtil authUtil;

    public RoomMessageController(PlaybackCoordinator playbackCoordinator, AuthUtil authUtil) {
        this.playbackCoordinator = playbackCoordinator;
        this.authUtil = authUtil;
    }

    /**
     * Handles playback commands (PLAY, PAUSE, SEEK) sent by the room host.
     * Destination: /app/watch-parties/{roomId}/playback
     */
    @MessageMapping("/watch-parties/{roomId}/playback")
    public void handlePlaybackCommand(@DestinationVariable String roomId,
                                      @Payload PlaybackCommandMessage command,
                                      Principal principal) {
        if (principal instanceof Authentication auth) {
            Long userId = resolveUserId(auth);
            String username = auth.getName();
            playbackCoordinator.handlePlaybackCommand(roomId, userId, username, command);
        } else {
            log.warn("Unauthenticated playback command dropped for room {}", roomId);
        }
    }

    /**
     * Handles synchronization requests sent by any admitted participant.
     * Destination: /app/watch-parties/{roomId}/sync
     */
    @MessageMapping("/watch-parties/{roomId}/sync")
    public void handleSyncRequest(@DestinationVariable String roomId,
                                  Principal principal) {
        if (principal instanceof Authentication auth) {
            Long userId = resolveUserId(auth);
            String username = auth.getName();
            playbackCoordinator.handleSyncRequest(roomId, userId, username);
        } else {
            log.warn("Unauthenticated sync request dropped for room {}", roomId);
        }
    }

    private Long resolveUserId(Authentication auth) {
        if (auth.getPrincipal() instanceof UserDetailsImpl impl) {
            return impl.getId();
        }
        User user = authUtil.requireAuthenticatedUser(auth);
        return user.getId();
    }
}

