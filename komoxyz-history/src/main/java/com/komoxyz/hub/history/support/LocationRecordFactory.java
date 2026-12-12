package com.komoxyz.hub.history.support;

import com.komoxyz.hub.history.domain.LocationRecord;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 位置消息 → {@code location_history} 行。
 *
 * <p><b>id 必须是确定性的</b>：RocketMQ 是至少一次投递，重投同一条位置必须落到同一个
 * {@code (id, ts)} 上，才能让 {@code ON CONFLICT (id, ts) DO NOTHING} 真正幂等。
 * 随机 UUID 永远不冲突，等于没有幂等 —— {@code (provider_id, ts)} 会重复出现两次。
 *
 * <p>{@code timestamp_generated} 缺失时用 {@code ingested_at} 兜底并 WARN：
 * 用 {@code now()} 静默填充看起来一样，但会把"设备时钟缺失"伪装成"恰好此刻上报"，
 * 时序分析（迟到、漂移）从此失真。同一进程里 WARN 做限流，避免刷爆日志。
 */
@Component
public class LocationRecordFactory {

    private static final Logger log = LoggerFactory.getLogger(LocationRecordFactory.class);

    private final AtomicLong missingTimestamp = new AtomicLong();

    /**
     * @param ingestedAt 本服务收到消息的时间（UTC），由调用方传一次，整批共用一个值
     * @return 记录；{@code wgs84} 缺失时仍返回记录（{@code geom} 为 null），
     *         因为"某 provider 在此刻上报过"本身就是历史事实
     */
    public LocationRecord from(LocationMessageView message, OffsetDateTime ingestedAt) {
        OffsetDateTime ts = message.timestampGenerated();
        if (ts == null) {
            ts = ingestedAt;
            long occurrences = missingTimestamp.incrementAndGet();
            if (occurrences <= 5 || occurrences % 1000 == 0) {
                log.warn("location without timestamp_generated ({} occurrences so far), "
                                + "falling back to ingested_at {}: provider={}, source={}",
                        occurrences, ingestedAt, message.providerId(), message.source());
            }
        }

        LocationRecord record = new LocationRecord();
        record.setId(deterministicId(message.providerId(), ts, message.source()));
        record.setTs(ts);
        record.setTsSent(message.timestampSent());
        record.setProviderId(message.providerId());
        record.setProviderType(message.providerType());
        record.setTrackableId(parseUuid(message.trackableId()));
        record.setZoneId(message.zoneId());
        record.setSource(message.source());

        if (message.hasWgs84()) {
            record.setLon(message.wgs84()[0]);
            record.setLat(message.wgs84()[1]);
        }
        record.setZ(message.altitude());

        if (message.hasLocal()) {
            record.setLocalX(message.local()[0]);
            record.setLocalY(message.local()[1]);
            record.setLocalZ(message.local().length > 2 ? message.local()[2] : null);
        }

        // 列语义是"上报时的原始 CRS"；规范缺省 local（不是 EPSG:4326）
        record.setCrs(message.originalCrs() == null || message.originalCrs().isBlank()
                ? "local" : message.originalCrs().trim());

        record.setAccuracy(toFloat(message.accuracy()));
        record.setSpeed(toFloat(message.speed()));
        record.setCourse(toFloat(message.course()));
        record.setFloor(message.floor());
        record.setElevationRef(validElevationRef(message.elevationRef()));
        record.setProperties(message.properties());
        record.setIngestedAt(ingestedAt);
        return record;
    }

    /**
     * 幂等键：{@code providerId | ts(Instant) | source}。
     *
     * <p>带 {@code source} 是因为一个 provider 可能同时以 zone 与 foreign_id 两种 source
     * 出现在不同消息里；不带会让后一条被静默丢掉。{@code ts} 用 {@code Instant} 而不是
     * 本地时间字符串，避免时区表示不同造成"同一条位置两个 id"。
     */
    static UUID deterministicId(String providerId, OffsetDateTime ts, String source) {
        String key = (providerId == null ? "" : providerId) + '|'
                + ts.toInstant() + '|'
                + (source == null ? "" : source);
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
    }

    private static UUID parseUuid(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** CHECK 只允许 {@code floor}/{@code wgs84}；脏值置 null，别让一条消息把整批 INSERT 打回。 */
    private static String validElevationRef(String value) {
        if ("floor".equals(value) || "wgs84".equals(value)) {
            return value;
        }
        return null;
    }

    private static Float toFloat(Double value) {
        return value == null ? null : value.floatValue();
    }
}
