package com.komoxyz.hub.stream.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * 推送通道参数。
 *
 * <p>{@code instanceId} 不是"给人看的名字"，它决定 consumer group 后缀：
 * 广播模式下每个实例必须是<b>独立的组</b>，否则同一组的实例会分摊消息，
 * 一半会话收不到自己的数据。它同时拼进 MQTT client id —— 两个实例用同一个 id
 * 会被 broker 互相踢下线，现场表现为"随机一个实例的推送时断时续"。
 *
 * @param consumerGroup      consumer group 前缀
 * @param instanceId         实例标识，只允许 {@code [A-Za-z0-9_-]}
 * @param locationTopic      {@code hub_location_normalized}
 * @param fenceEventTopic    {@code hub_fence_event}
 * @param collisionEventTopic {@code hub_collision_event}
 * @param entityChangedTopic {@code hub_entity_changed}
 * @param snapshotTtlSeconds zone/anchor 快照兜底 TTL
 * @param heartbeatIntervalMs WS ping 帧间隔
 * @param allowedOrigins     握手允许的 Origin
 * @param maxTextMessageBytes 单帧上限
 * @param sendTimeLimitMs    单次写超时（超时即判定慢客户端并关闭）
 * @param sendBufferBytes    单个会话的发送缓冲上限
 */
@ConfigurationProperties(prefix = "komoxyz.stream")
public record StreamProperties(
        @DefaultValue("komoxyz-stream") String consumerGroup,
        @DefaultValue("local") String instanceId,
        @DefaultValue("hub_location_normalized") String locationTopic,
        @DefaultValue("hub_fence_event") String fenceEventTopic,
        @DefaultValue("hub_collision_event") String collisionEventTopic,
        @DefaultValue("hub_entity_changed") String entityChangedTopic,
        @DefaultValue("60") long snapshotTtlSeconds,
        @DefaultValue("30000") long heartbeatIntervalMs,
        @DefaultValue("*") List<String> allowedOrigins,
        @DefaultValue("1048576") int maxTextMessageBytes,
        @DefaultValue("5000") int sendTimeLimitMs,
        @DefaultValue("1048576") int sendBufferBytes) {

    /** 本实例独占的 consumer group（每个 topic 再各自加后缀）。 */
    public String instanceConsumerGroup() {
        return consumerGroup + "-" + instanceId;
    }

    /** 同一 broker 上唯一的 MQTT client id 后缀。 */
    public String instanceSuffix() {
        return instanceId;
    }
}
