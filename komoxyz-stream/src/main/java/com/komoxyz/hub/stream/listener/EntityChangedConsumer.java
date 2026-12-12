package com.komoxyz.hub.stream.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.crs.DefaultCrsService;
import com.komoxyz.hub.stream.repository.MongoAnchorLookup;
import com.komoxyz.hub.stream.repository.ZoneSnapshotRepository;
import com.komoxyz.hub.stream.support.EntityChangedMessage;

import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 消费 {@code hub_entity_changed}：zone / anchor 快照失效。
 *
 * <p>为什么必须监听：{@code local} 投影依赖 zone 的标定参数。zone 改了而快照没失效时，
 * 本服务会继续按旧标定算 local —— 客户端拿到的是"看起来正常、实际偏了"的坐标，
 * 而且没有任何报错。60s TTL 只是兜底，不能当主路径（改完标定要立刻生效）。
 *
 * <p>反序列化失败只记 WARN 不抛：抛出去会让 RocketMQ 反复重投这条坏消息，
 * 而它的价值只是"少一次立即刷新"，下次广播或 TTL 到期会补上。
 */
@Component
@RocketMQMessageListener(
        topic = "${komoxyz.stream.entity-changed-topic}",
        consumerGroup = "${komoxyz.stream.consumer-group}-${komoxyz.stream.instance-id}-entity")
public class EntityChangedConsumer implements RocketMQListener<String> {

    private static final Logger log = LoggerFactory.getLogger(EntityChangedConsumer.class);

    private final ObjectMapper mapper;
    private final ZoneSnapshotRepository zones;
    private final MongoAnchorLookup anchors;
    private final DefaultCrsService crsService;

    public EntityChangedConsumer(ObjectMapper mapper, ZoneSnapshotRepository zones,
                                 MongoAnchorLookup anchors, DefaultCrsService crsService) {
        this.mapper = mapper;
        this.zones = zones;
        this.anchors = anchors;
        this.crsService = crsService;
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
            case "zone" -> {
                if (event.clearsAll()) {
                    zones.clear();
                } else {
                    zones.invalidate(event.id());
                }
                // 仿射解按 Zone 对象缓存；标定改了必须整表清，否则旧解一直命中
                crsService.invalidate();
            }
            case "anchor" -> {
                if (event.clearsAll()) {
                    anchors.clear();
                    crsService.invalidate();
                } else {
                    anchors.invalidate(event.id());
                    // anchor 变了，依赖它的 gcp zone 的解也失效了。无法精确反查是哪个 zone，
                    // 整表清比留着错解安全（重建成本是一次高斯消元）
                    crsService.invalidate();
                }
            }
            // fence / provider / trackable 与本服务的投影无关：围栏几何不参与推送，
            // provider/trackable 的元数据本服务不缓存（这里是显式记录，不是遗漏）
            default -> log.debug("no stream cache for entity type {}", type);
        }
    }
}
