package com.komoxyz.hub.entity.service.support;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * 读 ingest 写入 Redis 的 provider 传感器快照（{@code provider:sensors:{provider_id}} 的 hash field）。
 *
 * <p><b>为什么不能只读档案</b>：{@code PUT /providers/{id}/sensors} 由 ingest 接，
 * 它先写这个 hash 再转发；Mongo 档案里的 {@code sensors} 字段是另一条路径（建档/同步），
 * 不保证随每次上报更新。只读档案会让"刚上报的传感器"读不到，返回上一轮的旧值。
 *
 * <p>与 {@link LatestLocationReader} 同一条原则：entity 只<b>读</b> ingest 的产物，
 * 读不到才回落到 Mongo，绝不在这里重算。
 */
@Component
public class SensorReader {

    /** 与 ingest 的 {@code RedisLatestLocationStore.SENSORS_PREFIX} 必须逐字一致。 */
    private static final String KEY_PREFIX = "provider:sensors:";
    private static final String FIELD = "sensors";

    private static final Logger log = LoggerFactory.getLogger(SensorReader.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;

    public SensorReader(StringRedisTemplate redis, ObjectMapper mapper) {
        this.redis = redis;
        this.mapper = mapper;
    }

    /** Redis 里没有（或内容坏掉）时返回 empty，由调用方回落到档案。 */
    public Optional<JsonNode> read(String providerId) {
        if (providerId == null) {
            return Optional.empty();
        }
        Object raw = redis.opsForHash().get(KEY_PREFIX + providerId, FIELD);
        if (raw == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(mapper.readTree(raw.toString()));
        } catch (JsonProcessingException e) {
            // 坏缓存当作"没有"：回落到档案，等下一次上报覆盖
            log.warn("corrupted sensor cache for provider {}: {}", providerId, e.getMessage());
            return Optional.empty();
        }
    }
}
