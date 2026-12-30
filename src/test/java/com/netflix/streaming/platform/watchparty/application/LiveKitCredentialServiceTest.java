package com.netflix.streaming.platform.watchparty.application;

import com.auth0.jwt.JWT;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.netflix.streaming.platform.watchparty.config.LiveKitProperties;
import com.netflix.streaming.platform.watchparty.dto.LiveKitTokenDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class LiveKitCredentialServiceTest {

    private LiveKitProperties properties;
    private LiveKitCredentialServiceImpl credentialService;

    @BeforeEach
    void setUp() {
        properties = new LiveKitProperties();
        properties.setUrl("https://test.livekit.cloud");
        properties.setApiKey("test-api-key");
        properties.setApiSecret("12345678901234567890123456789012"); // 32 chars secret

        credentialService = new LiveKitCredentialServiceImpl(properties);
    }

    @Test
    void testCreateAccessToken_validConfig_generatesTokenWithCorrectGrants() {
        LiveKitTokenDTO result = credentialService.createAccessToken("room-abc", 42L, "Alice");

        assertNotNull(result);
        assertNotNull(result.getToken());
        assertEquals("https://test.livekit.cloud", result.getLivekitUrl());
        assertEquals("room-room-abc", result.getRoomName());
        assertTrue(result.getParticipantIdentity().startsWith("user-42-"));

        // Verify that identity contains NO email or PII
        assertFalse(result.getParticipantIdentity().contains("@"));

        // Decode the JWT using Auth0 JWT (available transitively from LiveKit SDK)
        DecodedJWT decoded = JWT.decode(result.getToken());
        assertEquals("test-api-key", decoded.getIssuer());
        assertEquals(result.getParticipantIdentity(), decoded.getSubject());
        assertEquals("Alice", decoded.getClaim("name").asString());

        // Verify video grant claims
        Map<String, Object> videoGrant = decoded.getClaim("video").asMap();
        assertNotNull(videoGrant, "Video grant must be present in token claims");
        assertEquals(Boolean.TRUE, videoGrant.get("roomJoin"));
        assertEquals("room-room-abc", videoGrant.get("room"));
        assertEquals(Boolean.TRUE, videoGrant.get("canPublish"));
        assertEquals(Boolean.TRUE, videoGrant.get("canSubscribe"));
        assertEquals(Boolean.FALSE, videoGrant.get("roomAdmin"));

        // Verify strict publishing sources: only camera and microphone (NO screen-sharing)
        @SuppressWarnings("unchecked")
        List<String> sources = (List<String>) videoGrant.get("canPublishSources");
        assertNotNull(sources);
        assertTrue(sources.contains("camera"));
        assertTrue(sources.contains("microphone"));
        assertFalse(sources.contains("screen_share"), "Screen share must NOT be permitted in MVP");
    }

    @Test
    void testCreateAccessToken_missingConfig_throwsIllegalStateException() {
        properties.setApiKey(null);
        properties.setApiSecret(null);

        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                credentialService.createAccessToken("room-abc", 42L, "Alice"));

        assertTrue(ex.getMessage().contains("LiveKit is not configured"));
    }

    @Test
    void testIsConfigured_checksApiKeyAndSecret() {
        assertTrue(credentialService.isConfigured());

        properties.setApiKey("");
        assertFalse(credentialService.isConfigured());

        properties.setApiKey("key");
        properties.setApiSecret("");
        assertFalse(credentialService.isConfigured());
    }
}

