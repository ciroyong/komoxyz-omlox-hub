package com.komoxyz.hub.ingest.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.model.location.Location;
import com.komoxyz.hub.ingest.config.IngestProperties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

/**
 * {@link LatestLocationStore} 的 Redis 实现。
 *
 * <p>热态内容见 {@link LatestLocationStore} 的类注释：存 {@link Location}，
 * 不存投递 DTO。
 *
 * <p>{@code deleteAll} 用 {@code SCAN} 而不是 {@code KEYS}：{@code DELETE /providers/locations}
 * 是低频管理操作，但一次 {@code KEYS loc:latest:*} 会阻塞整个 Redis 实例，
 * 而 ingest 每个点都要访问它。分页扫描 + 分批删除是同一件事的可用版本。
 */
@Component
public class RedisLatestLocationStore implements LatestLocationStore {

    public static final String LATEST_PREFIX = "loc:latest:";
    public static final String LAST_TS_PREFIX = "loc:last_ts:";
    public static final String SENSORS_PREFIX = "provider:sensors:";

    /** sensor 在 Hash 里的字段名（规范把 sensors 当作 provider 的一个属性）。 */
    private static final String SENSORS_FIELD = "sensors";
    private static final int SCAN_COUNT = 500;
    private static final int DELETE_BATCH = 500;

    private static final Logger log = LoggerFactory.getLogger(RedisLatestLocationStore.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final IngestProperties properties;

    public RedisLatestLocationStore(StringRedisTemplate redis, ObjectMapper mapper, IngestProperties properties) {
        this.redis = redis;
        this.mapper = mapper;
        this.properties = properties;
    }

    @Override
    public Optional<Long> lastTimestampMillis(String providerId) {
        String raw = redis.opsForValue().get(LAST_TS_PREFIX + providerId);
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Long.parseLong(raw.trim()));
        } catch (NumberFormatException e) {
            // 脏值不该让上报一直失败：当作"没有记录"，本条会被接受并覆盖掉它
            log.warn("corrupted {} for provider {}: {}", LAST_TS_PREFIX, providerId, raw);
            return Optional.empty();
        }
    }

    @Override
    public void rememberTimestamp(String providerId, long epochMillis, long ttlSeconds) {
        redis.opsForValue().set(LAST_TS_PREFIX + providerId, Long.toString(epochMillis),
                Duration.ofSeconds(Math.max(1L, ttlSeconds)));
    }

    @Override
    public void saveLatest(String providerId, Location location, long ttlSeconds) {
        try {
            redis.opsForValue().set(LATEST_PREFIX + providerId, mapper.writeValueAsString(location),
                    Duration.ofSeconds(Math.max(1L, ttlSeconds)));
        } catch (JsonProcessingException e) {
            // 序列化失败是我们的 bug，但也不该打断投递：消息本身还能出去
            log.error("failed to serialize latest location of provider {}: {}", providerId, e.getMessage());
        }
    }

    @Override
    public void deleteProvider(String providerId) {
        redis.delete(java.util.List.of(
                LATEST_PREFIX + providerId,
                LAST_TS_PREFIX + providerId,
                SENSORS_PREFIX + providerId));
    }

    @Override
    public void deleteAll() {
        long deleted = 0;
        for (String pattern : java.util.List.of(LATEST_PREFIX + "*", LAST_TS_PREFIX + "*", SENSORS_PREFIX + "*")) {
            Set<String> keys = scanKeys(pattern);
            for (int from = 0; from < keys.size(); from += DELETE_BATCH) {
                long to = Math.min(from + DELETE_BATCH, keys.size());
                deleted += redis.delete(java.util.List.copyOf(keys).subList((int) from, (int) to));
            }
        }
        log.info("cleared {} hot-state keys (latest / last_ts / sensors)", deleted);
    }

    @Override
    public void saveSensors(String providerId, String rawJson, long ttlSeconds) {
        String key = SENSORS_PREFIX + providerId;
        redis.opsForHash().put(key, SENSORS_FIELD, rawJson);
        redis.expire(key, Duration.ofSeconds(Math.max(1L, properties.sensorTtlSeconds())));
    }

    @Override
    public String findSensors(String providerId) {
        Object raw = redis.opsForHash().get(SENSORS_PREFIX + providerId, SENSORS_FIELD);
        return raw == null ? null : raw.toString();
    }

    private Set<String> scanKeys(String pattern) {
        Set<String> keys = new HashSet<>();
        redis.execute((RedisCallback<Void>) connection -> {
            ScanOptions options = ScanOptions.scanOptions().match(pattern).count(SCAN_COUNT).build();
            try (Cursor<byte[]> cursor = connection.keyCommands().scan(options)) {
                while (cursor.hasNext()) {
                    keys.add(new String(cursor.next(), StandardCharsets.UTF_8));
                }
            }
            return null;
        });
        return keys;
    }
}
