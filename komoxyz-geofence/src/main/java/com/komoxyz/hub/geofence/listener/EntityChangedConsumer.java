package com.komoxyz.hub.geofence.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.geofence.repository.FenceRepository;
import com.komoxyz.hub.geofence.repository.ProviderSnapshotRepository;
import com.komoxyz.hub.geofence.repository.TrackableSnapshotRepository;
import com.komoxyz.hub.geofence.support.EntityChangedMessage;

import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 消费 {@code hub_entity_changed}：围栏索引重建 + provider/trackable 快照失效。
 *
 * <p>围栏几何是<b>全量</b>载入内存索引的，改了围栏（挪点、改半径、改容差）后不重建，
 * 本服务会一直按旧几何判定，且没有任何报错。定时刷新做不到"改完立刻生效"
 * （围栏状态机对边界很敏感，一分钟的旧几何足以产生一连串错误的 ENTER/EXIT）。
 *
 * <p>反序列化失败只记 WARN 不抛：抛出去会让 RocketMQ 反复重投这条坏消息，
 * 而它的价值仅仅是"少一次立即刷新"，围栏下次重启/下次广播会补上。
 *
 * <p>与 {@code LocationConsumer} 的消费组必须<b>不同</b>：同一个 consumerGroup 订阅
 * 两个 topic 会共享队列分配与重试队列，一侧积压会拖住另一侧。
 */
@Component
@RocketMQMessageListener(
        topic = "${komoxyz.geofence.entity-changed-topic}",
        consumerGroup = "${komoxyz.geofence.consumer-group}-entity")
public class EntityChangedConsumer implements RocketMQListener<String> {

    private static final Logger log = LoggerFactory.getLogger(EntityChangedConsumer.class);

    private final ObjectMapper mapper;
    private final FenceRepository fences;
    private final ProviderSnapshotRepository providers;
    private final TrackableSnapshotRepository trackables;

    public EntityChangedConsumer(ObjectMapper mapper, FenceRepository fences,
                                 ProviderSnapshotRepository providers,
                                 TrackableSnapshotRepository trackables) {
        this.mapper = mapper;
        this.fences = fences;
        this.providers = providers;
        this.trackables = trackables;
    }

    @Override
    public void onMessage(String payload) {
        EntityChangedMessage event;
        try {
            event = mapper.readValue(payload, EntityChangedMessage.class);
        } catch (JsonProcessingException e) {
            log.warn("ignoring unparseable entity-changed payload, caches will expire by ttl: {}", payload);
            return;
        }
        apply(event);
    }

    private void apply(EntityChangedMessage event) {
        String type = event.entityType();
        if (type == null) {
            return;
        }
        log.debug("entity changed: type={}, id={}, op={}", type, event.id(), event.op());
        switch (type) {
            case "fence" -> fences.rebuild();
            case "provider" -> {
                if (event.clearsAll()) {
                    providers.clear();
                } else {
                    providers.invalidate(event.id());
                }
            }
            case "trackable" -> {
                // 缓存键是 provider_id，无法按 trackable id 精确失效，只能整表清
                trackables.clear();
            }
            // zone 的标定只影响 ingest 的 local -> wgs84 换算；围栏用的是 zone 内的 local
            // 坐标本身，几何不随标定变化，因此不需要重建索引（这里是显式记录，不是遗漏）
            default -> log.debug("no geofence cache for entity type {}", type);
        }
    }
}
