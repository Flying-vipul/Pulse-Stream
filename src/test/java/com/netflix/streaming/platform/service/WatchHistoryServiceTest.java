package com.netflix.streaming.platform.service;

import com.netflix.streaming.platform.exceptions.APIException;
import com.netflix.streaming.platform.model.Content;
import com.netflix.streaming.platform.model.Profile;
import com.netflix.streaming.platform.model.WatchHistory;
import com.netflix.streaming.platform.payload.HeartbeatRequest;
import com.netflix.streaming.platform.repositories.ContentRepository;
import com.netflix.streaming.platform.repositories.WatchHistoryRepository;
import com.netflix.streaming.platform.security.AuthUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.core.Authentication;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class WatchHistoryServiceTest {

    @InjectMocks
    private WatchHistoryServiceImpl watchHistoryService;

    @Mock
    private WatchHistoryRepository watchHistoryRepository;

    @Mock
    private ContentRepository contentRepository;

    @Mock
    private AuthUtil authUtil;

    @Mock
    private Authentication authentication;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    void testUpdateProgress_InvalidProgress() {
        HeartbeatRequest req = new HeartbeatRequest(1L, null, -5);
        assertThrows(APIException.class, () -> watchHistoryService.updateProgress(authentication, 1L, req));
    }

    @Test
    void testUpdateProgress_ProfileOwnershipDenied() {
        when(authUtil.requireOwnedProfile(any(), eq(authentication)))
            .thenThrow(new APIException("Access denied: profile does not belong to the authenticated user."));

        HeartbeatRequest req = new HeartbeatRequest(1L, null, 10);
        assertThrows(APIException.class, () -> watchHistoryService.updateProgress(authentication, 1L, req));
    }

    @Test
    void testUpdateProgress_Success() {
        Profile profile = new Profile();
        profile.setId(1L);

        Content content = new Content();
        content.setId(1L);
        content.setDurationMinutes(120);

        when(authUtil.requireOwnedProfile(eq(1L), eq(authentication))).thenReturn(profile);
        when(contentRepository.findById(1L)).thenReturn(Optional.of(content));
        when(watchHistoryRepository.findByProfileAndContentAndEpisode(profile, content, null))
                .thenReturn(Optional.empty());

        HeartbeatRequest req = new HeartbeatRequest(1L, null, 100);
        watchHistoryService.updateProgress(authentication, 1L, req);

        verify(watchHistoryRepository, times(1)).save(any(WatchHistory.class));
    }

    @Test
    void testGetActiveWatchHistory_DeduplicatesSeriesByContent() {
        Profile profile = new Profile();
        profile.setId(1L);

        Content content = new Content();
        content.setId(10L);
        content.setTitle("Awesome Series");

        WatchHistory wh1 = new WatchHistory();
        wh1.setId(1L);
        wh1.setContent(content);
        wh1.setStoppedAtSeconds(120);

        WatchHistory wh2 = new WatchHistory();
        wh2.setId(2L);
        wh2.setContent(content);
        wh2.setStoppedAtSeconds(60);

        when(authUtil.requireOwnedProfile(eq(1L), eq(authentication))).thenReturn(profile);
        when(watchHistoryRepository.findByProfileAndIsCompletedFalseOrderByLastWatchedAtDesc(profile))
                .thenReturn(List.of(wh1, wh2));

        var result = watchHistoryService.getActiveWatchHistory(authentication, 1L);
        assertEquals(1, result.size());
        assertEquals(10L, result.get(0).getContentId());
    }

    @Test
    void testRemoveFromWatchHistory() {
        Profile profile = new Profile();
        profile.setId(1L);

        Content content = new Content();
        content.setId(5L);

        when(authUtil.requireOwnedProfile(eq(1L), eq(authentication))).thenReturn(profile);
        when(contentRepository.findById(5L)).thenReturn(Optional.of(content));

        watchHistoryService.removeFromWatchHistory(authentication, 1L, 5L);
        verify(watchHistoryRepository, times(1)).deleteByProfileAndContent(profile, content);
    }
}

