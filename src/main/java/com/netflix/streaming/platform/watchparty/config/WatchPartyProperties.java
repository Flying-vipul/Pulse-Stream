package com.netflix.streaming.platform.watchparty.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Type-safe configuration properties for Watch Party rooms, participants, and timeouts.
 * Loaded from 'app.watch-party.*' in application.yml.
 */
@Configuration
@ConfigurationProperties(prefix = "app.watch-party")
@Data
public class WatchPartyProperties {

    /**
     * Master switch to enable or disable Watch Party feature without redeploying.
     */
    private boolean enabled = true;

    /**
     * Maximum admitted participants allowed per Watch Party room (including host).
     * MVP maximum: 10.
     */
    private int maxParticipants = 10;

    /**
     * Grace period in seconds for unexpected guest or host disconnections.
     * During this period, the participant's slot is retained.
     */
    private int reconnectGraceSeconds = 90;

    /**
     * Maximum room lifetime in hours before the room expires and is purged from Redis.
     */
    private int maxRoomLifetimeHours = 4;

    /**
     * Initial timeout in seconds to wait for the host to establish WebSocket connection
     * before closing an unjoined room.
     */
    private int initialHostTimeoutSeconds = 60;

    /**
     * Maximum duration in hours for which an invitation token remains valid.
     * Must not exceed maximum room lifetime.
     */
    private int invitationExpirationHours = 4;
}

