package com.netflix.streaming.platform.watchparty.infrastructure.websocket.service;

import com.netflix.streaming.platform.model.Content;
import com.netflix.streaming.platform.repositories.ContentRepository;
import com.netflix.streaming.platform.watchparty.domain.*;
import com.netflix.streaming.platform.watchparty.dto.PlaybackStateDTO;
import com.netflix.streaming.platform.watchparty.infrastructure.WatchRoomRepository;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto.PlaybackCommandMessage;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto.RoomEvent;
import com.netflix.streaming.platform.watchparty.infrastructure.websocket.dto.RoomEventType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PlaybackCoordinatorTest {

    @InjectMocks
    private PlaybackCoordinatorImpl playbackCoordinator;

    @Mock
    private WatchRoomRepository watchRoomRepository;

    @Mock
    private ContentRepository contentRepository;

    @Mock
    private RoomEventPublisher eventPublisher;

    private WatchRoom openRoom;
    private Content testMovie;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);

        testMovie = new Content();
        testMovie.setId(100L);
        testMovie.setTitle("Inception");
        testMovie.setDurationMinutes(120); // 120 mins = 7,200,000 ms

        PlaybackState state = PlaybackState.builder()
                .status(PlaybackStatus.PAUSED)
                .positionMs(0L)
                .anchorServerTimeMs(System.currentTimeMillis())
                .sequence(1L)
                .playbackRate(1.0)
                .build();

        Participant host = Participant.builder()
                .userId(1L)
                .status(ParticipantStatus.ACTIVE)
                .isHost(true)
                .build();

        Participant guest = Participant.builder()
                .userId(2L)
                .status(ParticipantStatus.ACTIVE)
                .isHost(false)
                .build();

        Map<Long, Participant> participants = new HashMap<>();
        participants.put(1L, host);
        participants.put(2L, guest);

        openRoom = WatchRoom.builder()
                .roomId("room-1")
                .contentId(100L)
                .hostUserId(1L)
                .status(RoomStatus.OPEN)
                .playbackState(state)
                .participants(participants)
                .build();
    }

    @Test
    void testHandlePlaybackCommand_hostPlay_incrementsSequenceAndBroadcasts() {
        when(watchRoomRepository.findById("room-1")).thenReturn(Optional.of(openRoom));
        when(contentRepository.findById(100L)).thenReturn(Optional.of(testMovie));

        PlaybackCommandMessage command = PlaybackCommandMessage.builder()
                .action(PlaybackCommandType.PLAY)
                .positionMs(5000L)
                .playbackRate(1.0)
                .sequence(1L)
                .build();

        playbackCoordinator.handlePlaybackCommand("room-1", 1L, "host@example.com", command);

        assertEquals(PlaybackStatus.PLAYING, openRoom.getPlaybackState().getStatus());
        assertEquals(5000L, openRoom.getPlaybackState().getPositionMs());
        assertEquals(2L, openRoom.getPlaybackState().getSequence());
        verify(watchRoomRepository, times(1)).save(openRoom);

        ArgumentCaptor<RoomEvent> eventCaptor = ArgumentCaptor.forClass(RoomEvent.class);
        verify(eventPublisher, times(1)).publishToRoom(eq("room-1"), eventCaptor.capture());

        RoomEvent published = eventCaptor.getValue();
        assertEquals(RoomEventType.PLAYBACK_STATE, published.getType());
        assertTrue(published.getPayload() instanceof PlaybackStateDTO);
        PlaybackStateDTO dto = (PlaybackStateDTO) published.getPayload();
        assertEquals(PlaybackStatus.PLAYING, dto.getStatus());
        assertEquals(2L, dto.getSequence());
    }

    @Test
    void testHandlePlaybackCommand_hostPause_updatesStateAndBroadcasts() {
        openRoom.getPlaybackState().setStatus(PlaybackStatus.PLAYING);
        openRoom.getPlaybackState().setSequence(2L);

        when(watchRoomRepository.findById("room-1")).thenReturn(Optional.of(openRoom));
        when(contentRepository.findById(100L)).thenReturn(Optional.of(testMovie));

        PlaybackCommandMessage command = PlaybackCommandMessage.builder()
                .action(PlaybackCommandType.PAUSE)
                .positionMs(10000L)
                .playbackRate(1.0)
                .sequence(2L)
                .build();

        playbackCoordinator.handlePlaybackCommand("room-1", 1L, "host@example.com", command);

        assertEquals(PlaybackStatus.PAUSED, openRoom.getPlaybackState().getStatus());
        assertEquals(10000L, openRoom.getPlaybackState().getPositionMs());
        assertEquals(3L, openRoom.getPlaybackState().getSequence());
        verify(watchRoomRepository, times(1)).save(openRoom);
        verify(eventPublisher, times(1)).publishToRoom(eq("room-1"), any(RoomEvent.class));
    }

    @Test
    void testHandlePlaybackCommand_hostSeek_updatesPositionAndBroadcasts() {
        when(watchRoomRepository.findById("room-1")).thenReturn(Optional.of(openRoom));
        when(contentRepository.findById(100L)).thenReturn(Optional.of(testMovie));

        PlaybackCommandMessage command = PlaybackCommandMessage.builder()
                .action(PlaybackCommandType.SEEK)
                .positionMs(45000L)
                .playbackRate(1.0)
                .sequence(1L)
                .build();

        playbackCoordinator.handlePlaybackCommand("room-1", 1L, "host@example.com", command);

        assertEquals(45000L, openRoom.getPlaybackState().getPositionMs());
        assertEquals(2L, openRoom.getPlaybackState().getSequence());
        verify(watchRoomRepository, times(1)).save(openRoom);
        verify(eventPublisher, times(1)).publishToRoom(eq("room-1"), any(RoomEvent.class));
    }

    @Test
    void testHandlePlaybackCommand_nonHostCommand_rejectedWithHostOnlyError() {
        when(watchRoomRepository.findById("room-1")).thenReturn(Optional.of(openRoom));

        PlaybackCommandMessage command = PlaybackCommandMessage.builder()
                .action(PlaybackCommandType.PLAY)
                .positionMs(5000L)
                .build();

        // User 2L is a guest, not the host
        playbackCoordinator.handlePlaybackCommand("room-1", 2L, "guest@example.com", command);

        verify(eventPublisher, times(1)).sendErrorToUser(eq("guest@example.com"), eq("HOST_ONLY"), anyString());
        verify(watchRoomRepository, never()).save(any());
        verify(eventPublisher, never()).publishToRoom(anyString(), any());
    }

    @Test
    void testHandlePlaybackCommand_roomClosed_rejectedWithRoomClosedError() {
        openRoom.setStatus(RoomStatus.CLOSED);
        when(watchRoomRepository.findById("room-1")).thenReturn(Optional.of(openRoom));

        PlaybackCommandMessage command = PlaybackCommandMessage.builder()
                .action(PlaybackCommandType.PLAY)
                .positionMs(5000L)
                .build();

        playbackCoordinator.handlePlaybackCommand("room-1", 1L, "host@example.com", command);

        verify(eventPublisher, times(1)).sendErrorToUser(eq("host@example.com"), eq("ROOM_CLOSED"), anyString());
        verify(watchRoomRepository, never()).save(any());
    }

    @Test
    void testHandlePlaybackCommand_negativePosition_rejected() {
        when(watchRoomRepository.findById("room-1")).thenReturn(Optional.of(openRoom));

        PlaybackCommandMessage command = PlaybackCommandMessage.builder()
                .action(PlaybackCommandType.SEEK)
                .positionMs(-500L)
                .build();

        playbackCoordinator.handlePlaybackCommand("room-1", 1L, "host@example.com", command);

        verify(eventPublisher, times(1)).sendErrorToUser(eq("host@example.com"), eq("INVALID_POSITION"), anyString());
        verify(watchRoomRepository, never()).save(any());
    }

    @Test
    void testHandlePlaybackCommand_positionExceedsMovieDuration_rejected() {
        when(watchRoomRepository.findById("room-1")).thenReturn(Optional.of(openRoom));
        when(contentRepository.findById(100L)).thenReturn(Optional.of(testMovie));

        // 120 mins = 7,200,000 ms; command sends 8,000,000 ms
        PlaybackCommandMessage command = PlaybackCommandMessage.builder()
                .action(PlaybackCommandType.SEEK)
                .positionMs(8_000_000L)
                .build();

        playbackCoordinator.handlePlaybackCommand("room-1", 1L, "host@example.com", command);

        verify(eventPublisher, times(1)).sendErrorToUser(eq("host@example.com"), eq("INVALID_POSITION"), anyString());
        verify(watchRoomRepository, never()).save(any());
    }

    @Test
    void testHandlePlaybackCommand_staleSequence_resyncsWithoutApplyingStale() {
        openRoom.getPlaybackState().setSequence(5L);
        when(watchRoomRepository.findById("room-1")).thenReturn(Optional.of(openRoom));
        when(contentRepository.findById(100L)).thenReturn(Optional.of(testMovie));

        PlaybackCommandMessage staleCommand = PlaybackCommandMessage.builder()
                .action(PlaybackCommandType.PLAY)
                .positionMs(1000L)
                .sequence(2L) // Stale: sequence 2 < current sequence 5
                .build();

        playbackCoordinator.handlePlaybackCommand("room-1", 1L, "host@example.com", staleCommand);

        // Does NOT save or increment sequence
        verify(watchRoomRepository, never()).save(any());
        // Resyncs current state to user
        verify(eventPublisher, times(1)).sendSnapshotToUser(eq("host@example.com"), eq("room-1"), any(PlaybackStateDTO.class));
        verify(eventPublisher, never()).publishToRoom(anyString(), any());
    }

    @Test
    void testHandleSyncRequest_admittedUser_receivesSnapshot() {
        when(watchRoomRepository.findById("room-1")).thenReturn(Optional.of(openRoom));

        playbackCoordinator.handleSyncRequest("room-1", 2L, "guest@example.com");

        verify(eventPublisher, times(1)).sendSnapshotToUser(eq("guest@example.com"), eq("room-1"), any(PlaybackStateDTO.class));
    }
}

