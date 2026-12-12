package com.komoxyz.hub.ops.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * {@code komoxyz.ops.*}。
 *
 * <p>运维面的参数分三类，混在一起会调错：
 * <ul>
 *   <li><b>身份</b>：{@code tenant-id} / {@code version} / {@code api-version} / {@code vendor}
 *       —— 决定响应里写什么，不决定行为</li>
 *   <li><b>租约</b>：{@code lease-lock-ttl} 是 Redis 锁的存活期（防止两个实例同时续签），
 *       {@code lease-ttl} 是返回给客户端的租约时长，{@code grace-period} 是停止服务前的宽限</li>
 *   <li><b>汇总</b>：{@code stream-service-id} / {@code scan-count} / {@code ws-metrics-timeout}
 *       —— 决定从别的实例或 Redis 取数据的范围与超时</li>
 * </ul>
 *
 * <p>{@code tenant-id} 是单租户部署的默认归属，与 {@code komoxyz.history.tenant-id}
 * 保持同一语义；多租户由网关注入 {@code X-Tenant} 后再扩。
 */
@ConfigurationProperties("komoxyz.ops")
public record OpsProperties(
        @DefaultValue("default") String tenantId,
        @DefaultValue("1.0.0-SNAPSHOT") String version,
        @DefaultValue("1.2.1") String apiVersion,
        @DefaultValue("komoxyz") String vendor,
        @DefaultValue("30s") Duration leaseLockTtl,
        @DefaultValue("24h") Duration leaseTtl,
        @DefaultValue("7d") Duration gracePeriod,
        @DefaultValue("30d") Duration trialPeriod,
        @DefaultValue("trial@komoxyz.local") String customerEmail,
        @DefaultValue("lock:license:lease") String leaseLockKey,
        @DefaultValue("komoxyz-stream") String streamServiceId,
        @DefaultValue("hub_location_normalized") String locationTopic,
        @DefaultValue("500") int scanCount,
        @DefaultValue("2s") Duration wsMetricsTimeout) {
}
