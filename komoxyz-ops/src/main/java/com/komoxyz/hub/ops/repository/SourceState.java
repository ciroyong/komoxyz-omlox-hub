package com.komoxyz.hub.ops.repository;

import java.time.OffsetDateTime;

/**
 * 一个位置数据源（provider）的当前状态。
 *
 * <p>{@code id} 是 provider_id（MAC / RFID TID 等字符串），不是 UUID。
 * {@code lastTimestampMillis} 取自 Redis {@code loc:last_ts:{provider_id}}，
 * 由 ingest 在投递成功后写入——它表示"最后一次被接受的上报"，而不是"最后一次读到的值"。
 *
 * @param providerTypeWire 从 {@code loc:latest:*} 里的 {@code provider_type} 取到的 wire 值，
 *                         可能为 null（热态已过期而 last_ts 还在）
 */
public record SourceState(
        String id,
        long lastTimestampMillis,
        String providerTypeWire) {

    public OffsetDateTime lastUpdateReceived() {
        return OffsetDateTime.ofInstant(
                java.time.Instant.ofEpochMilli(lastTimestampMillis), java.time.ZoneOffset.UTC);
    }
}
