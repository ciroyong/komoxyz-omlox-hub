package com.komoxyz.hub.ingest.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 管线的时间与缓存参数。
 *
 * <p>为什么 TTL 要拆成四个而不是写死：位置热态的过期时间必须跟着
 * {@code fence_timeout} 走（geofence 判超时要读到最后一条位置），
 * 而幂等窗口与 sensor 保留期是完全不同的生命周期，混成一个值会两边都不对。
 *
 * @param snapshotTtlSeconds           zone/provider/trackable 本地快照的兜底过期时间
 * @param defaultFenceTimeoutSeconds   取不到 provider/trackable 的 fence_timeout 时的缺省值
 * @param lastTsTtlSeconds             {@code loc:last_ts:*} 的保留期（幂等窗口）
 * @param sensorTtlSeconds             {@code provider:sensors:*} 的保留期
 * @param requireKnownProvider        位置写入是否要求 provider 档案已存在（默认关）
 */
@ConfigurationProperties(prefix = "komoxyz.ingest")
public record IngestProperties(
        @DefaultValue("60") long snapshotTtlSeconds,
        @DefaultValue("300") long defaultFenceTimeoutSeconds,
        @DefaultValue("3600") long lastTsTtlSeconds,
        @DefaultValue("86400") long sensorTtlSeconds,
        @DefaultValue("false") boolean requireKnownProvider) {

    /**
     * 位置热态的 TTL：<b>3 倍</b> fence_timeout。
     *
     * <p>少于 3 倍时，设备静默超过一个超时周期后 geofence 会读不到最后位置而漏判 EXIT；
     * 放大到 3 倍是给"容差 + 重连 + 时钟抖动"留余量。
     */
    public long locationTtlSeconds(Double fenceTimeoutSeconds) {
        double timeout = fenceTimeoutSeconds == null || fenceTimeoutSeconds <= 0
                ? defaultFenceTimeoutSeconds
                : fenceTimeoutSeconds;
        return Math.max(1L, (long) Math.ceil(timeout * 3));
    }
}
