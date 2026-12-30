package com.netflix.streaming.platform.watchparty.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class RedisConfigTest {

    private final RedisConfig redisConfig = new RedisConfig();

    @Test
    void testRedisObjectMapperSupportsJavaTime() {
        ObjectMapper mapper = redisConfig.redisObjectMapper();
        assertNotNull(mapper);

        LocalDateTime now = LocalDateTime.now();
        assertDoesNotThrow(() -> {
            String json = mapper.writeValueAsString(now);
            assertNotNull(json);
        });
    }

    @Test
    void testRedisTemplateUsesJsonAndStringSerializers() {
        RedisConnectionFactory factory = mock(RedisConnectionFactory.class);
        ObjectMapper mapper = redisConfig.redisObjectMapper();

        RedisTemplate<String, Object> template = redisConfig.redisTemplate(factory, mapper);

        assertNotNull(template);
        assertInstanceOf(StringRedisSerializer.class, template.getKeySerializer());
        assertInstanceOf(StringRedisSerializer.class, template.getHashKeySerializer());
        assertInstanceOf(GenericJackson2JsonRedisSerializer.class, template.getValueSerializer());
        assertInstanceOf(GenericJackson2JsonRedisSerializer.class, template.getHashValueSerializer());
    }

    @Test
    void testJsonSerializationRoundTrip() {
        ObjectMapper mapper = redisConfig.redisObjectMapper();
        GenericJackson2JsonRedisSerializer serializer = new GenericJackson2JsonRedisSerializer(mapper);

        Map<String, Object> state = new HashMap<>();
        state.put("roomId", "test-room-123");
        state.put("positionMs", 15400L);
        state.put("status", "PLAYING");

        byte[] serialized = serializer.serialize(state);
        assertNotNull(serialized);

        @SuppressWarnings("unchecked")
        Map<String, Object> deserialized = (Map<String, Object>) serializer.deserialize(serialized);

        assertNotNull(deserialized);
        assertEquals("test-room-123", deserialized.get("roomId"));
        assertEquals(15400L, ((Number) deserialized.get("positionMs")).longValue());
        assertEquals("PLAYING", deserialized.get("status"));
    }
}

