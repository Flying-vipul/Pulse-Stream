package com.netflix.streaming.platform.watchparty.controller;

import com.netflix.streaming.platform.watchparty.application.LiveKitWebhookService;
import livekit.LivekitModels;
import livekit.LivekitWebhook.WebhookEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LiveKitWebhookControllerTest {

    @InjectMocks
    private LiveKitWebhookController controller;

    @Mock
    private LiveKitWebhookService webhookService;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    void testHandleWebhook_validEvent_returnsOk() {
        String rawBody = "{\"event\":\"participant_joined\"}";
        String authHeader = "Bearer valid.signature.token";

        WebhookEvent event = WebhookEvent.newBuilder()
                .setId("event-1")
                .setEvent("participant_joined")
                .setRoom(LivekitModels.Room.newBuilder().setName("room-1").build())
                .build();

        when(webhookService.verifyAndParse(rawBody, authHeader)).thenReturn(event);

        ResponseEntity<Map<String, String>> response = controller.handleWebhook(authHeader, rawBody);

        assertNotNull(response);
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("ok", response.getBody().get("status"));
        verify(webhookService, times(1)).processWebhookEvent(event);
    }

    @Test
    void testHandleWebhook_invalidSignature_throwsUnauthorized() {
        String rawBody = "{\"event\":\"participant_joined\"}";
        String authHeader = "Bearer tampered.signature";

        when(webhookService.verifyAndParse(rawBody, authHeader))
                .thenThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid webhook signature"));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                controller.handleWebhook(authHeader, rawBody));

        assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatusCode());
    }
}

