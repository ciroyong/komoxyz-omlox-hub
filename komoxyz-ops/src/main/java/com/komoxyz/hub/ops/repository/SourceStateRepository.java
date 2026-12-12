package com.komoxyz.hub.ops.repository;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.ops.config.OpsProperties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * 从 Redis 读取 ingest 写下的数据源状态。
 *
 * <p><b>只能用 SCAN</b>：{@code loc:last_ts:*} 在生产里可能是上万甚至更多，一次
 * {@code KEYS loc:last_ts:*} 会把单线程的 Redis 卡住，而 ingest 每个点都要访问它。
 * 分页游标是同一件事的可用版本（设计要求见 §9 / §11.2）。
 *
 * <p>数据源清单来自 {@code loc:last_ts:*}（ingest 成功投递后写，TTL 1h）；
 * 类型来自 {@code loc:latest:*} 的 {@code provider_type}——这两个键的生命周期不同，
 * last_ts 可能还在而 latest 已过期，所以类型允许缺失（调用方按 unknown 处理）。
 */
@Component
public class SourceStateRepository {

    static final String LAST_TS_PREFIX = "loc:last_ts:";
    static final String LATEST_PREFIX = "loc:latest:";

    private static final Logger log = LoggerFactory.getLogger(SourceStateRepository.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final OpsProperties properties;

    public SourceStateRepository(StringRedisTemplate redis, ObjectMapper mapper, OpsProperties properties) {
        this.redis = redis;
        this.mapper = mapper;
        this.properties = properties;
    }

    public List<SourceState> findAll() {
        Set<String> ids = new TreeSet<>();
        for (String key : scanKeys(LAST_TS_PREFIX + "*")) {
            ids.add(key.substring(LAST_TS_PREFIX.length()));
        }
        List<SourceState> states = new ArrayList<>(ids.size());
        for (String id : ids) {
            Optional<SourceState> state = read(id);
            state.ifPresent(states::add);
        }
        return states;
    }

    public Optional<SourceState> findById(String providerId) {
        if (providerId == null || providerId.isBlank()) {
            return Optional.empty();
        }
        return read(providerId);
    }

    /**
     * 按 zone 汇总"当前有多少 provider 在该 zone、最后一次上报是什么时候"。
     *
     * <p>键是 {@code Location.source}——ingest 用它承载 zone 的 id（或 foreign_id）。
     * 值里的 {@code lastUpdate} 取 {@code timestamp_generated}，缺失时退回当前时间。
     */
    public Map<String, ZoneActivity> zoneActivity() {
        Map<String, ZoneActivity> activity = new LinkedHashMap<>();
        for (String key : scanKeys(LATEST_PREFIX + "*")) {
            String providerId = key.substring(LATEST_PREFIX.length());
            String raw = redis.opsForValue().get(key);
            if (raw == null || raw.isBlank()) {
                continue;
            }
            try {
                JsonNode node = mapper.readTree(raw);
                String source = text(node, "source");
                if (source == null || source.isBlank()) {
                    continue;
                }
                OffsetDateTime timestamp = timestamp(node, "timestamp_generated");
                activity.merge(source, new ZoneActivity(1L, timestamp), ZoneActivity::merge);
            } catch (Exception e) {
                // 脏的缓存值不该让整个 /health 失败：跳过并记一条
                log.warn("ignoring unreadable {}: {}", key, e.getMessage());
            }
        }
        return activity;
    }

    /** @param providers 该 zone 当前有热态位置的 provider 数；@param lastUpdate 最近一次位置时间 */
    public record ZoneActivity(long providers, OffsetDateTime lastUpdate) {

        ZoneActivity merge(ZoneActivity other) {
            OffsetDateTime latest = lastUpdate;
            if (other.lastUpdate != null && (latest == null || other.lastUpdate.isAfter(latest))) {
                latest = other.lastUpdate;
            }
            return new ZoneActivity(providers + other.providers, latest);
        }
    }

    private Optional<SourceState> read(String providerId) {
        String raw = redis.opsForValue().get(LAST_TS_PREFIX + providerId);
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        long timestamp;
        try {
            timestamp = Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            log.warn("corrupted {} for provider {}: {}", LAST_TS_PREFIX, providerId, raw);
            return Optional.empty();
        }
        return Optional.of(new SourceState(providerId, timestamp, providerType(providerId)));
    }

    private String providerType(String providerId) {
        String raw = redis.opsForValue().get(LATEST_PREFIX + providerId);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return text(mapper.readTree(raw), "provider_type");
        } catch (Exception e) {
            log.debug("latest location of {} is unreadable: {}", providerId, e.getMessage());
            return null;
        }
    }

    private Set<String> scanKeys(String pattern) {
        Set<String> keys = new TreeSet<>();
        redis.execute((RedisCallback<Void>) connection -> {
            ScanOptions options = ScanOptions.scanOptions()
                    .match(pattern)
                    .count(Math.max(1, properties.scanCount()))
                    .build();
            try (Cursor<byte[]> cursor = connection.keyCommands().scan(options)) {
                while (cursor.hasNext()) {
                    keys.add(new String(cursor.next(), StandardCharsets.UTF_8));
                }
            }
            return null;
        });
        return keys;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static OffsetDateTime timestamp(JsonNode node, String field) {
        String value = text(node, field);
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
