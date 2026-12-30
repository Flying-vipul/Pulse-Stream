package com.netflix.streaming.platform.watchparty.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class WatchPartyPropertiesTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(WatchPartyProperties.class)
            .withPropertyValues(
                    "app.watch-party.enabled=true",
                    "app.watch-party.max-participants=10",
                    "app.watch-party.reconnect-grace-seconds=90",
                    "app.watch-party.max-room-lifetime-hours=4",
                    "app.watch-party.initial-host-timeout-seconds=60",
                    "app.watch-party.invitation-expiration-hours=4"
            );

    @Test
    void testWatchPartyPropertiesBinding() {
        contextRunner.run(context -> {
            assertThat(context).hasSingleBean(WatchPartyProperties.class);
            WatchPartyProperties properties = context.getBean(WatchPartyProperties.class);
            assertThat(properties.isEnabled()).isTrue();
            assertThat(properties.getMaxParticipants()).isEqualTo(10);
            assertThat(properties.getReconnectGraceSeconds()).isEqualTo(90);
            assertThat(properties.getMaxRoomLifetimeHours()).isEqualTo(4);
            assertThat(properties.getInitialHostTimeoutSeconds()).isEqualTo(60);
            assertThat(properties.getInvitationExpirationHours()).isEqualTo(4);
        });
    }
}
