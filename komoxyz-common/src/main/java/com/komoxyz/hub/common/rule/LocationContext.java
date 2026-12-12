package com.komoxyz.hub.common.rule;

import com.komoxyz.hub.common.model.location.Location;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;

/**
 * 规则表达式的取值上下文：只有规范允许的 7 个字段。
 *
 * <p>{@code timestampDiff} 的定义是 <b>当前时间 减去 {@code timestamp_generated} 的毫秒数</b>
 * （数据延迟），不是两个 timestamp 相减，也不是"上报耗时"。
 *
 * @param type 是 {@code Location.provider_type} 的 wire 值 —— 规范里字段名叫 {@code type}，
 *             不是 {@code provider_type}
 */
public record LocationContext(
        Double accuracy,
        String providerId,
        String type,
        String source,
        Integer floor,
        Double speed,
        long timestampDiff) {

    /**
     * 从一条 {@code Location} 构造。
     *
     * @param now 统一传入，便于测试与"一次请求内只用同一个时钟"
     */
    public static LocationContext of(Location location, OffsetDateTime now) {
        OffsetDateTime generated = location.timestampGenerated() == null ? now : location.timestampGenerated();
        long diff = Duration.between(generated.toInstant(), now.toInstant()).toMillis();
        return new LocationContext(
                location.accuracy(),
                location.providerId(),
                location.providerType() == null ? null : location.providerType().wire(),
                location.source(),
                location.floor(),
                location.speed(),
                diff);
    }

    /** 便于调用方用 {@link Instant} 计时。 */
    public static LocationContext of(Location location, Instant now) {
        return of(location, now.atOffset(java.time.ZoneOffset.UTC));
    }
}
