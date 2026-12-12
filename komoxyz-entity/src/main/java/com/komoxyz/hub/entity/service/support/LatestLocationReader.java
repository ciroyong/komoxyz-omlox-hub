package com.komoxyz.hub.entity.service.support;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.location.Location;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * 读 ingest 写入 Redis 的最新位置（{@code loc:latest:{provider_id}}）。
 *
 * <p>entity 只<b>读</b>这个键：位置写入是 ingest 的职责。需要"重新处理最近一次位置"时
 * （{@code force_location_update}），也只能把原始位置重新投递回 {@code hub.location.normalized}，
 * 绝不能在 entity 里再实现一遍坐标变换 —— 两份变换实现必然漂移。
 */
@Component
public class LatestLocationReader {

    private static final String KEY_PREFIX = "loc:latest:";

    private static final Logger log = LoggerFactory.getLogger(LatestLocationReader.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;

    public LatestLocationReader(StringRedisTemplate redis, ObjectMapper mapper) {
        this.redis = redis;
        this.mapper = mapper;
    }

    public Optional<Location> latest(String providerId) {
        if (providerId == null) {
            return Optional.empty();
        }
        String json = redis.opsForValue().get(KEY_PREFIX + providerId);
        if (json == null || json.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(mapper.readValue(json, Location.class));
        } catch (JsonProcessingException e) {
            // 缓存内容坏掉不该让接口 500：当作"没有最新位置"，等下一次上报覆盖
            log.warn("corrupted location cache for provider {}: {}", providerId, e.getMessage());
            return Optional.empty();
        }
    }
}
