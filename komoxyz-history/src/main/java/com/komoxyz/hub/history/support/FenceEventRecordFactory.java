package com.komoxyz.hub.history.support;

import com.komoxyz.hub.history.domain.FenceEventRecord;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.UUID;

/**
 * {@code hub_fence_event} 消息 → {@code fence_event} 行。
 *
 * <p>两处映射只在这里做：
 * <ul>
 *   <li>wire {@code region_entry}/{@code region_exit} → DB CHECK 的 {@code ENTER}/{@code EXIT}</li>
 *   <li>事件时间 → 进入取 {@code entry_time}、离开取 {@code exit_time}</li>
 * </ul>
 *
 * <p>id 同样确定性派生：geofence 发的是随机 UUID，重投会变成两条事件；
 * 用 {@code fenceId|providerId|trackableId|type|ts} 派生后主键冲突即可去重。
 *
 * <p>消息不带坐标/zone/distance：对应的列留空，不臆造。{@code zone_id} 需要时
 * 用 {@code fence_id} 回查（Mongo 围栏快照），不在消费链路里做额外查询。
 */
@Component
public class FenceEventRecordFactory {

    /** 未知 wire 值返回 null：调用方跳过并 WARN，而不是抛异常堵住整个批次。 */
    public FenceEventRecord from(FenceEventMessageView message, OffsetDateTime ingestedAt) {
        String eventType = toDbEventType(message.eventType());
        if (eventType == null) {
            return null;
        }
        OffsetDateTime ts = switch (eventType) {
            case "EXIT" -> firstNonNull(message.exitTime(), message.entryTime(), ingestedAt);
            default -> firstNonNull(message.entryTime(), message.exitTime(), ingestedAt);
        };

        FenceEventRecord record = new FenceEventRecord();
        record.setId(deterministicId(message.fenceId(), message.providerId(), message.trackableId(), eventType, ts));
        record.setTs(ts);
        record.setFenceId(message.fenceId());
        record.setEventType(eventType);
        record.setProviderId(message.providerId());
        record.setTrackableId(message.trackableId());
        record.setZoneId(null);
        record.setLon(null);
        record.setLat(null);
        record.setZ(null);
        record.setDistance(null);
        record.setInTolerance(null);
        record.setEdgeId(null);
        record.setDerivedFrom(derivedFrom(message));
        record.setProperties(message.properties());
        return record;
    }

    static String toDbEventType(String wire) {
        if (wire == null) {
            return null;
        }
        return switch (wire.trim().toLowerCase(Locale.ROOT)) {
            case "region_entry" -> "ENTER";
            case "region_exit" -> "EXIT";
            case "enter" -> "ENTER";
            case "exit" -> "EXIT";
            case "update" -> "UPDATE";
            default -> null;
        };
    }

    static UUID deterministicId(UUID fenceId, String providerId, UUID trackableId, String eventType,
                                OffsetDateTime ts) {
        String key = String.valueOf(fenceId) + '|'
                + (providerId == null ? "" : providerId) + '|'
                + String.valueOf(trackableId) + '|'
                + eventType + '|'
                + ts.toInstant();
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
    }

    private static OffsetDateTime firstNonNull(OffsetDateTime... candidates) {
        for (OffsetDateTime candidate : candidates) {
            if (candidate != null) {
                return candidate;
            }
        }
        return null;
    }

    private static String derivedFrom(FenceEventMessageView message) {
        Object value = message.properties() == null ? null : message.properties().get("derived_from");
        return value instanceof String text && !text.isBlank() ? text : null;
    }
}
