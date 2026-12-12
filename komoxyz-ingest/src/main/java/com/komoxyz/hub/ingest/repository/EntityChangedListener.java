package com.komoxyz.hub.ingest.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.ingest.domain.RedisRuleSetSource;
import com.komoxyz.hub.ingest.support.EntityChangedEvent;
import com.komoxyz.hub.ingest.support.IngestTopics;

import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 消费 {@code hub_entity_changed}：zone/provider/trackable 快照的精确失效。
 *
 * <p><b>为什么必须有它</b>：Caffeine 的 60s TTL 只能兜底，不能当主路径。改了标定、
 * 删了 zone 之后，ingest 最多要按旧值算一分钟的位置 —— 在真实场地上这意味着一整批
 * 位置被算到错误坐标并写进历史表。广播是"改完立刻生效"的唯一手段。
 *
 * <p>{@code id="*"}（整表清空）必须清整个缓存：此时单条 id 的失效语义不再成立。
 *
 * <p>反序列化失败只记 WARN 不抛：抛出去会让 RocketMQ 反复重投这条坏消息，
 * 而它的价值仅仅是"少一次立即失效"，TTL 会补上。
 */
@Component
@RocketMQMessageListener(topic = IngestTopics.ENTITY_CHANGED, consumerGroup = "komoxyz-ingest-entity")
public class EntityChangedListener implements RocketMQListener<String> {

    private static final Logger log = LoggerFactory.getLogger(EntityChangedListener.class);

    private final ObjectMapper mapper;
    private final ZoneSnapshotRepository zones;
    private final ProviderSnapshotRepository providers;
    private final TrackableSnapshotRepository trackables;
    private final MongoAnchorLookup anchors;
    private final RedisRuleSetSource ruleSets;
    private final com.komoxyz.hub.common.crs.DefaultCrsService crsService;

    public EntityChangedListener(ObjectMapper mapper, ZoneSnapshotRepository zones,
                                 ProviderSnapshotRepository providers,
                                 TrackableSnapshotRepository trackables,
                                 MongoAnchorLookup anchors,
                                 RedisRuleSetSource ruleSets,
                                 com.komoxyz.hub.common.crs.DefaultCrsService crsService) {
        this.mapper = mapper;
        this.zones = zones;
        this.providers = providers;
        this.trackables = trackables;
        this.anchors = anchors;
        this.ruleSets = ruleSets;
        this.crsService = crsService;
    }

    @Override
    public void onMessage(String payload) {
        EntityChangedEvent event;
        try {
            event = mapper.readValue(payload, EntityChangedEvent.class);
        } catch (JsonProcessingException e) {
            log.warn("ignoring unparseable {} payload, caches will expire by ttl: {}",
                    IngestTopics.ENTITY_CHANGED, payload);
            return;
        }
        apply(event);
    }

    private void apply(EntityChangedEvent event) {
        String type = event.entityType();
        if (type == null) {
            return;
        }
        log.debug("entity changed: type={}, id={}, op={}", type, event.id(), event.op());
        switch (type) {
            case "zone" -> {
                if (event.clearsAll()) {
                    zones.clear();
                } else {
                    zones.invalidate(event.id());
                }
                // 仿射解按 zone 缓存，zone 变了必须清，否则会继续用旧控制点算坐标
                crsService.invalidate();
            }
            case "provider" -> {
                if (event.clearsAll()) {
                    providers.clear();
                } else {
                    providers.invalidate(event.id());
                }
            }
            case "trackable" -> {
                if (event.clearsAll()) {
                    trackables.clear();
                } else {
                    trackables.invalidate(event.id());
                }
            }
            case "anchor" -> {
                if (event.clearsAll()) {
                    anchors.clear();
                } else {
                    anchors.invalidate(event.id());
                }
                crsService.invalidate();
            }
            case "locating_ruleset" -> ruleSets.invalidate();
            // fence 与 ingest 无关：围栏判定在 geofence，本模块不缓存它
            default -> log.debug("no ingest cache for entity type {}", type);
        }
    }
}
