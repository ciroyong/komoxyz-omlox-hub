package com.komoxyz.hub.history.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * {@code komoxyz.history.*}。
 *
 * <p>攒批参数与查询缺省值是<b>两套</b>语义，不要混：
 * {@code batch-size}/{@code flush-interval} 决定写入延迟（越小越实时、SQL 次数越多）；
 * {@code default-window} 决定读路径的分区裁剪能力，缺了它就是一个会随月数线性变慢的全扫描。
 *
 * @param locationTopic   位置 topic；只能是下划线名（RocketMQ 字符集限制）
 * @param fenceEventTopic 围栏事件 topic，落 {@code fence_event}
 * @param collisionEventTopic 碰撞事件 topic，落 {@code collision_event}
 * @param flushInterval   攒批最长等待：到点即使没满 500 条也发，否则低流量下轨迹永远不落库
 * @param queueCapacity   攒批队列容量；满时阻塞消费线程（反压），不是丢弃
 * @param tenantId        单租户部署时的用量归属；多租户由网关 {@code X-Tenant} 注入后再扩
 * @param defaultWindow   请求不带 {@code from}/{@code to} 时的窗口
 * @param locationRetention 轨迹保留期，到期直接 DROP PARTITION（不是 DELETE）
 */
@ConfigurationProperties("komoxyz.history")
public record HistoryProperties(
        @DefaultValue("komoxyz-history-consumer") String consumerGroup,
        @DefaultValue("hub_location_normalized") String locationTopic,
        @DefaultValue("hub_fence_event") String fenceEventTopic,
        @DefaultValue("hub_collision_event") String collisionEventTopic,
        @DefaultValue("500") int batchSize,
        @DefaultValue("1s") Duration flushInterval,
        @DefaultValue("10000") int queueCapacity,
        @DefaultValue("default") String tenantId,
        @DefaultValue("24h") Duration defaultWindow,
        @DefaultValue("1000") int defaultLimit,
        @DefaultValue("5000") int maxLimit,
        @DefaultValue("0 5 0 * * ?") String partitionCron,
        @DefaultValue("90 days") String locationRetention,
        @DefaultValue("365 days") String eventRetention) {
}
