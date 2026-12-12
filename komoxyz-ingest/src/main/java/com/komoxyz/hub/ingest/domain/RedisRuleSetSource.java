package com.komoxyz.hub.ingest.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.komoxyz.hub.common.model.entity.Trackable;
import com.komoxyz.hub.common.model.rule.LocatingRule;
import com.komoxyz.hub.common.model.rule.RuleSet;
import com.komoxyz.hub.ingest.config.IngestProperties;

import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * 规则集来源：trackable 级优先，其次 Redis 的全局默认，Redis 读不到回落 Mongo。
 *
 * <p>为什么两级缓存（Redis + 本地）：Redis 是 entity 写入的热副本，但 ingest 每秒可能
 * 求值几万次，每次都走一次网络不合适；本地缓存 60s 过期，{@code hub_entity_changed}
 * 的 {@code locating_ruleset} 事件会立即失效。
 *
 * <p>Redis 缺失/损坏时读 Mongo 而不是返回空规则集：空规则集等于"全部接受"，
 * 会把本该被择优丢弃的低质量位置放进去，是个静默的语义错误。
 */
@Component
public class RedisRuleSetSource implements RuleSetSource {

    public static final String REDIS_KEY = "ruleset:default";

    private static final String COLLECTION = "locating_ruleset";
    private static final String DOCUMENT_ID = "default";
    private static final String CACHE_KEY = "default";

    private static final Logger log = LoggerFactory.getLogger(RedisRuleSetSource.class);

    private final StringRedisTemplate redis;
    private final MongoTemplate mongo;
    private final ObjectMapper mapper;
    private final Cache<String, RuleSet> cache;

    public RedisRuleSetSource(StringRedisTemplate redis, MongoTemplate mongo, ObjectMapper mapper,
                              IngestProperties properties) {
        this.redis = redis;
        this.mongo = mongo;
        this.mapper = mapper;
        this.cache = Caffeine.newBuilder()
                .maximumSize(64)
                .expireAfterWrite(Duration.ofSeconds(properties.snapshotTtlSeconds()))
                .build();
    }

    @Override
    public RuleSet resolve(Trackable trackable) {
        if (trackable != null && trackable.locatingRules() != null && !trackable.locatingRules().isEmpty()) {
            return trackable.locatingRules();
        }
        return cache.get(CACHE_KEY, key -> load());
    }

    @Override
    public void invalidate() {
        cache.invalidateAll();
    }

    private RuleSet load() {
        try {
            String json = redis.opsForValue().get(REDIS_KEY);
            if (json != null && !json.isBlank()) {
                // 值的线上形态是数组（RuleSet 的 @JsonValue 压平过），这里按 List 读最稳
                List<LocatingRule> rules = mapper.readValue(json, new TypeReference<List<LocatingRule>>() {
                });
                return new RuleSet(rules);
            }
        } catch (JsonProcessingException | RuntimeException e) {
            log.warn("failed to read {} from redis, falling back to mongo: {}", REDIS_KEY, e.getMessage());
        }
        return loadFromMongo();
    }

    private RuleSet loadFromMongo() {
        Document document = mongo.findById(DOCUMENT_ID, Document.class, COLLECTION);
        if (document == null) {
            return new RuleSet(List.of());
        }
        List<Object> raw = document.getList("rules", Object.class);
        List<LocatingRule> rules = mapper.convertValue(raw == null ? List.of() : raw,
                new TypeReference<List<LocatingRule>>() {
                });
        return new RuleSet(rules);
    }
}
