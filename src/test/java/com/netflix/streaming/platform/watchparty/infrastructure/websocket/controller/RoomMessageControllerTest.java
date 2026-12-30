package com.netflix.streaming.platform.watchparty.infrastructure.websocket.controller;

import com.netflix.streaming.platform.security.AuthUtil;
import com.netflix.streaming.platform.service.UserDetailsImpl;
import com.netflix.streaming.platform.watchparty.domain.PlaybackCommandType;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto.PlaybackCommandMessage;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.service.PlaybackCoordinator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;

import static org.mockito.Mockito.*;

class RoomMessageControllerTest {

    @InjectMocks
    private RoomMessageController controller;

    @Mock
    private PlaybackCoordinator playbackCoordinator;

    @Mock
    private AuthUtil authUtil;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    void testHandlePlaybackCommand_delegatesToCoordinator() {
        UserDetailsImpl userDetails = new UserDetailsImpl(10L, "Alice", "alice@example.com", "pass",
                List.of(new SimpleGrantedAuthority("ROLE_USER")), true, null);
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());

        PlaybackCommandMessage command = PlaybackCommandMessage.builder()
                .action(PlaybackCommandType.PLAY)
                .positionMs(5000L)
                .playbackRate(1.0)
                .build();

        controller.handlePlaybackCommand("room-100", command, auth);

        verify(playbackCoordinator, times(1))
                .handlePlaybackCommand("room-100", 10L, "alice@example.com", command);
    }

    @Test
    void testHandleSyncRequest_delegatesToCoordinator() {
        UserDetailsImpl userDetails = new UserDetailsImpl(10L, "Alice", "alice@example.com", "pass",
                List.of(new SimpleGrantedAuthority("ROLE_USER")), true, null);
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());

        controller.handleSyncRequest("room-100", auth);

        verify(playbackCoordinator, times(1))
                .handleSyncRequest("room-100", 10L, "alice@example.com");
    }
}

