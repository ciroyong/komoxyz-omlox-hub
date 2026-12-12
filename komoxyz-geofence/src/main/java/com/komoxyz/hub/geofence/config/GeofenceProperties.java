package com.komoxyz.hub.geofence.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 围栏服务的运行参数。
 *
 * <p><b>topic 缺省值只能用下划线</b>：RocketMQ 的 topic 字符集是
 * {@code ^[%|a-zA-Z0-9_-]+$}。点号形式（{@code hub.location.normalized}）
 * 会在客户端发送前直接抛 {@code MQClientException}，而消费侧表现为"一条消息都收不到"。
 *
 * @param floorHeightMeters     楼层高（米）：{@code floor × 楼层高} 得到该层底面 z
 * @param candidateMarginMeters 空间索引查询外扩（米）：容差可能来自 provider/trackable
 * @param snapshotTtlSeconds    provider/trackable 快照的兜底过期时间
 * @param sweepIntervalMs       超时扫描间隔；EXIT(TIMEOUT) 靠它产出
 * @param collidingIntervalMs   {@code colliding} 事件的重发间隔
 */
@ConfigurationProperties(prefix = "komoxyz.geofence")
public record GeofenceProperties(
        @DefaultValue("komoxyz-geofence-locnorm") String consumerGroup,
        @DefaultValue("hub_location_normalized") String locationTopic,
        @DefaultValue("hub_fence_event") String fenceEventTopic,
        @DefaultValue("hub_collision_event") String collisionEventTopic,
        @DefaultValue("hub_entity_changed") String entityChangedTopic,
        @DefaultValue("hub_dlq") String dlqTopic,
        @DefaultValue("60") long snapshotTtlSeconds,
        @DefaultValue("3.0") double floorHeightMeters,
        @DefaultValue("5.0") double candidateMarginMeters,
        @DefaultValue("1000") long sweepIntervalMs,
        @DefaultValue("1000") long collidingIntervalMs) {
}
