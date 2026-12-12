package com.komoxyz.hub.entity.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.rule.LocatingRule;
import com.komoxyz.hub.common.model.rule.RuleSet;
import com.komoxyz.hub.common.rule.LocatingRuleCompiler;
import com.komoxyz.hub.entity.repository.EntityRepository;

import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Date;
import java.util.List;

/**
 * 全局默认规则集（{@code /trackables/rules/locating}）的存取。
 *
 * <p>为什么存 Mongo 又写 Redis：Mongo 是权威副本（可审计、可回滚），
 * Redis 的 {@code ruleset:default} 是 ingest/geofence 的热路径读缓存（设计 §11.2）。
 * 写库成功后再刷新缓存，顺序不能反 —— 反了会出现"缓存是新的、库里是旧的"。
 *
 * <p>PUT 必须逐条编译表达式：非法表达式在这里就该 400，而不是等 ingest 第一次求值才炸。
 */
@Service
public class LocatingRuleSetService {

    public static final String ENTITY_TYPE = "locating_ruleset";
    public static final String REDIS_KEY = "ruleset:default";

    private static final String COLLECTION = "locating_ruleset";
    private static final String DOCUMENT_ID = "default";
    private static final Logger log = LoggerFactory.getLogger(LocatingRuleSetService.class);

    private final MongoTemplate mongo;
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final EntityChangedBus bus;

    public LocatingRuleSetService(MongoTemplate mongo, StringRedisTemplate redis, ObjectMapper mapper,
                                  EntityChangedBus bus) {
        this.mongo = mongo;
        this.redis = redis;
        this.mapper = mapper;
        this.bus = bus;
    }

    public RuleSet load() {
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

    public RuleSet save(RuleSet rules) {
        List<LocatingRule> list = rules.rules();
        for (LocatingRule rule : list) {
            if (rule == null || rule.expression() == null || rule.priority() == null) {
                throw HubException.badRequest("each locating rule requires expression and priority");
            }
            LocatingRuleCompiler.validate(rule.expression());
        }
        List<Object> raw = mapper.convertValue(list, new TypeReference<List<Object>>() {
        });
        Document existing = mongo.findById(DOCUMENT_ID, Document.class, COLLECTION);
        // version 必须是 int32、updatedAt 必须是 BSON date：mongo-init.js 的 $jsonSchema 如此声明
        if (existing == null) {
            mongo.insert(new Document("_id", DOCUMENT_ID)
                    .append("rules", raw)
                    .append("version", 1)
                    .append("updatedAt", Date.from(Instant.now())), COLLECTION);
        } else {
            long version = EntityRepository.versionOf(existing);
            Query query = new Query(Criteria.where("_id").is(DOCUMENT_ID).and("version").is(version));
            Update update = new Update()
                    .set("rules", raw)
                    .set("updatedAt", Date.from(Instant.now()))
                    .inc("version", 1);
            if (mongo.updateFirst(query, update, COLLECTION).getModifiedCount() != 1) {
                throw HubException.conflict("locating ruleset was modified concurrently, re-read and retry");
            }
        }
        refreshCache(rules);
        bus.publish(ENTITY_TYPE, DOCUMENT_ID, null, "update");
        return rules;
    }

    /** Redis 刷新失败不阻断写库：缓存过期后 ingest 会回落读库（本服务提供 load）。 */
    private void refreshCache(RuleSet rules) {
        try {
            redis.opsForValue().set(REDIS_KEY, mapper.writeValueAsString(rules));
        } catch (JsonProcessingException | RuntimeException e) {
            log.error("failed to refresh {} in redis, ingest will fall back to mongo: {}", REDIS_KEY, e.getMessage());
        }
    }

    /** 广播出口，抽成接口便于单测时不启动 RocketMQ。 */
    public interface EntityChangedBus {
        void publish(String entityType, String id, Long version, String op);
    }
}
