package com.netflix.streaming.platform.watchparty.application;

import com.netflix.streaming.platform.watchparty.config.LiveKitProperties;
import livekit.LivekitModels;
import livekit.LivekitWebhook.WebhookEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class LiveKitWebhookServiceTest {

    private LiveKitProperties properties;
    private LiveKitWebhookServiceImpl webhookService;

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);

        properties = new LiveKitProperties();
        properties.setUrl("https://test.livekit.cloud");
        properties.setApiKey("test-api-key");
        properties.setApiSecret("secret12345678901234567890123456");

        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);

        webhookService = new LiveKitWebhookServiceImpl(properties, stringRedisTemplate);
    }

    @Test
    void testVerifyAndParse_missingHeader_throwsUnauthorized() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                webhookService.verifyAndParse("{\"event\":\"room_started\"}", null));

        assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatusCode());
        assertTrue(ex.getReason().contains("Missing Authorization header"));
    }

    @Test
    void testVerifyAndParse_invalidSignature_throwsUnauthorized() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                webhookService.verifyAndParse("{\"event\":\"room_started\"}", "Bearer invalid.signature.jwt"));

        assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatusCode());
        assertTrue(ex.getReason().contains("Invalid webhook signature"));
    }

    @Test
    void testVerifyAndParse_unconfiguredService_throwsUnauthorized() {
        properties.setApiKey(null);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                webhookService.verifyAndParse("{\"event\":\"room_started\"}", "Bearer some-token"));

        assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatusCode());
        assertTrue(ex.getReason().contains("LiveKit is not configured"));
    }

    @Test
    void testProcessWebhookEvent_deduplicatesDuplicateEvent() {
        WebhookEvent event = WebhookEvent.newBuilder()
                .setId("event-uuid-1234")
                .setEvent("participant_joined")
                .setRoom(LivekitModels.Room.newBuilder().setName("room-xyz").build())
                .setParticipant(LivekitModels.ParticipantInfo.newBuilder().setIdentity("user-10-abc").build())
                .build();

        // First delivery: key does not exist -> setIfAbsent returns TRUE
        when(valueOperations.setIfAbsent(eq("watchparty:livekit:event:event-uuid-1234"), eq("PROCESSED"), any(Duration.class)))
                .thenReturn(true);

        assertDoesNotThrow(() -> webhookService.processWebhookEvent(event));

        // Second delivery (retry from LiveKit): key already exists -> setIfAbsent returns FALSE
        when(valueOperations.setIfAbsent(eq("watchparty:livekit:event:event-uuid-1234"), eq("PROCESSED"), any(Duration.class)))
                .thenReturn(false);

        assertDoesNotThrow(() -> webhookService.processWebhookEvent(event));
    }
}

