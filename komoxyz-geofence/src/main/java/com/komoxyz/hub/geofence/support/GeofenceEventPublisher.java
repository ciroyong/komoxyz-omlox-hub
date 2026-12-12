package com.komoxyz.hub.geofence.support;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.model.event.CollisionEvent;
import com.komoxyz.hub.common.model.event.FenceEvent;
import com.komoxyz.hub.geofence.config.GeofenceProperties;

import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 围栏/碰撞事件的投递。
 *
 * <p><b>发的是自己序列化好的 JSON 字符串，不是 POJO</b>：{@code syncSendOrderly(topic, pojo, key)}
 * 会用 rocketmq-spring 自带的 ObjectMapper（默认 camelCase），而本服务注入的是 common 的
 * SNAKE_CASE mapper。同一个进程里两种命名策略并存，发出去的消息字段名取决于用哪个重载 ——
 * 下游按 snake_case 解析会全部读成 null。T04 已在 ingest 的出站消息上踩过这个坑。
 *
 * <p>顺序：围栏事件按 {@code provider_id}、碰撞事件按 {@code trackable_id} 分区，
 * 保证同一主体的 ENTER/EXIT（或 START/END）不会颠倒。
 */
@Component
public class GeofenceEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(GeofenceEventPublisher.class);

    private final RocketMQTemplate rocketMq;
    private final ObjectMapper mapper;
    private final GeofenceProperties properties;

    public GeofenceEventPublisher(RocketMQTemplate rocketMq, ObjectMapper mapper, GeofenceProperties properties) {
        this.rocketMq = rocketMq;
        this.mapper = mapper;
        this.properties = properties;
    }

    public void publishFenceEvent(FenceEvent event, String providerId) {
        sendOrderly(properties.fenceEventTopic(), event, providerId);
    }

    public void publishCollisionEvent(CollisionEvent event, String trackableId) {
        sendOrderly(properties.collisionEventTopic(), event, trackableId);
    }

    /**
     * 处理不了的原始报文进死信。
     *
     * <p>失败只记日志：这里已经是失败路径，再抛会让消费线程/定时任务因为
     * "记录失败失败了"而崩掉。
     */
    public void deadLetter(String reason, String payload, String detail) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("reason", reason);
        envelope.put("detail", detail);
        envelope.put("occurred_at", OffsetDateTime.now().toString());
        envelope.put("payload", payload);
        try {
            rocketMq.syncSend(properties.dlqTopic(), serialize(envelope));
        } catch (RuntimeException e) {
            log.error("failed to publish to {} (reason={}), payload dropped: {}",
                    properties.dlqTopic(), reason, payload, e);
        }
    }

    private void sendOrderly(String topic, Object event, String hashKey) {
        String payload = serialize(event);
        try {
            rocketMq.syncSendOrderly(topic, payload, hashKey == null ? "" : hashKey);
        } catch (RuntimeException e) {
            // 消息发不出去不能让状态机回滚：状态已经落了，重复位置不会重发 ENTER。
            // 这里的代价是"事件丢失"，必须显式报错，靠日志/监控发现。
            log.error("failed to publish {} for key {}, state already persisted: {}",
                    topic, hashKey, e.getMessage());
        }
    }

    private String serialize(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("event is not serializable: " + e.getMessage(), e);
        }
    }
}
