package com.netflix.streaming.platform.watchparty.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.netflix.streaming.platform.exceptions.APIException;
import com.netflix.streaming.platform.watchparty.domain.WatchRoom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.Optional;

@Repository
public class RedisWatchRoomRepository implements WatchRoomRepository {

    private static final Logger log = LoggerFactory.getLogger(RedisWatchRoomRepository.class);

    private static final String ROOM_KEY_PREFIX = "watchparty:room:";
    private static final String INVITE_KEY_PREFIX = "watchparty:invite:";

    @Autowired
    private RedisTemplate<String, Object> redisTemplate;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired(required = false)
    private ObjectMapper redisObjectMapper;

    private String roomKey(String roomId) {
        return ROOM_KEY_PREFIX + roomId;
    }

    private String inviteKey(String tokenHash) {
        return INVITE_KEY_PREFIX + tokenHash;
    }

    @Override
    public WatchRoom save(WatchRoom room, Duration ttl) {
        String key = roomKey(room.getRoomId());
        try {
            redisTemplate.opsForValue().set(key, room, ttl);
            log.debug("Saved WatchParty room: {} with TTL: {}", room.getRoomId(), ttl);
            return room;
        } catch (DataAccessException e) {
            log.error("Redis outage while saving WatchRoom {}: {}", room.getRoomId(), e.getMessage());
            throw new APIException("Watch Party storage service is temporarily unreachable.");
        }
    }

    @Override
    public WatchRoom save(WatchRoom room) {
        String key = roomKey(room.getRoomId());
        try {
            Long expireSeconds = redisTemplate.getExpire(key);
            Duration ttl = (expireSeconds != null && expireSeconds > 0)
                    ? Duration.ofSeconds(expireSeconds)
                    : Duration.ofHours(4);
            return save(room, ttl);
        } catch (DataAccessException e) {
            log.error("Redis outage checking expire for WatchRoom {}: {}", room.getRoomId(), e.getMessage());
            return save(room, Duration.ofHours(4));
        }
    }

    @Override
    public Optional<WatchRoom> findById(String roomId) {
        if (roomId == null || roomId.isBlank()) {
            return Optional.empty();
        }
        String key = roomKey(roomId);
        try {
            Object raw = redisTemplate.opsForValue().get(key);
            if (raw == null) {
                return Optional.empty();
            }
            if (raw instanceof WatchRoom watchRoom) {
                return Optional.of(watchRoom);
            }
            if (redisObjectMapper != null) {
                WatchRoom converted = redisObjectMapper.convertValue(raw, WatchRoom.class);
                return Optional.ofNullable(converted);
            }
            return Optional.empty();
        } catch (DataAccessException e) {
            log.error("Redis outage during findById for room {}: {}", roomId, e.getMessage());
            return Optional.empty();
        } catch (Exception e) {
            log.error("Failed to deserialize WatchRoom from Redis key {}: {}", key, e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public Optional<String> findRoomIdByInviteTokenHash(String tokenHash) {
        if (tokenHash == null || tokenHash.isBlank()) {
            return Optional.empty();
        }
        String key = inviteKey(tokenHash);
        try {
            String roomId = stringRedisTemplate.opsForValue().get(key);
            return Optional.ofNullable(roomId);
        } catch (DataAccessException e) {
            log.error("Redis outage during invite lookup for hash {}: {}", tokenHash, e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public void linkInviteTokenHash(String tokenHash, String roomId, Duration ttl) {
        String key = inviteKey(tokenHash);
        try {
            stringRedisTemplate.opsForValue().set(key, roomId, ttl);
            log.debug("Linked invitation hash to room: {} with TTL: {}", roomId, ttl);
        } catch (DataAccessException e) {
            log.error("Redis outage linking invite token {}: {}", tokenHash, e.getMessage());
            throw new APIException("Watch Party storage service is temporarily unreachable.");
        }
    }

    @Override
    public void unlinkInviteTokenHash(String tokenHash) {
        if (tokenHash != null && !tokenHash.isBlank()) {
            try {
                stringRedisTemplate.delete(inviteKey(tokenHash));
            } catch (DataAccessException e) {
                log.warn("Redis outage unlinking invite token {}: {}", tokenHash, e.getMessage());
            }
        }
    }

    @Override
    public void deleteById(String roomId) {
        if (roomId == null || roomId.isBlank()) return;
        try {
            findById(roomId).ifPresent(room -> {
                if (room.getInvitationTokenHash() != null) {
                    unlinkInviteTokenHash(room.getInvitationTokenHash());
                }
            });
            redisTemplate.delete(roomKey(roomId));
            log.info("Deleted WatchParty room from Redis: {}", roomId);
        } catch (DataAccessException e) {
            log.warn("Redis outage deleting room {}: {}", roomId, e.getMessage());
        }
    }

    @Override
    public boolean existsById(String roomId) {
        if (roomId == null || roomId.isBlank()) return false;
        try {
            Boolean exists = redisTemplate.hasKey(roomKey(roomId));
            return Boolean.TRUE.equals(exists);
        } catch (DataAccessException e) {
            log.error("Redis outage checking exists for room {}: {}", roomId, e.getMessage());
            return false;
        }
    }
}

