package com.komoxyz.hub.history.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.enums.CollisionEventType;
import com.komoxyz.hub.common.model.event.CollisionEvent;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.common.model.location.Collision;
import com.komoxyz.hub.history.domain.CollisionEventRecord;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * {@code hub_collision_event} 消息 → {@code collision_event} 行。
 *
 * <p>三处映射只在这里做：
 * <ul>
 *   <li>wire {@code collision_start}/{@code colliding}/{@code collision_end} →
 *       DB CHECK 的 {@code START}/{@code COLLIDING}/{@code END}</li>
 *   <li>两方 trackable 排序成 {@code trackable_a < trackable_b}（DDL 的 {@code ck_collision_pair}）</li>
 *   <li>碰撞点取两方 position 的中点；缺一方就留空，不臆造</li>
 * </ul>
 *
 * <p>id 确定性派生（{@code a|b|type|ts}）：geofence 每次投递都是新 UUID，
 * 重投会变成两条记录；派生后主键冲突即可去重。{@code colliding} 是周期重发、时间不同，
 * 因此仍能保留多条 —— 这正是"持续碰撞"的时间线。
 *
 * <p>结构不完整（不是恰好两方 / id 不是 UUID / 两方相同）返回 null，调用方 WARN 后跳过。
 */
@Component
public class CollisionEventRecordFactory {

    private final ObjectMapper mapper;

    public CollisionEventRecordFactory(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public CollisionEventRecord from(CollisionEvent event, OffsetDateTime ingestedAt) {
        if (event == null || event.collisionType() == null) {
            return null;
        }
        List<Collision> parties = event.collisions();
        if (parties == null || parties.size() != 2) {
            return null;
        }
        Collision first = parties.get(0);
        Collision second = parties.get(1);
        UUID a = parseUuid(first);
        UUID b = parseUuid(second);
        if (a == null || b == null || a.equals(b)) {
            return null;
        }
        if (a.compareTo(b) > 0) {
            UUID swap = a;
            a = b;
            b = swap;
        }

        String eventType = dbEventType(event.collisionType());
        OffsetDateTime ts = eventTime(event, ingestedAt);

        CollisionEventRecord record = new CollisionEventRecord();
        record.setId(deterministicId(a, b, eventType, ts));
        record.setTs(ts);
        record.setEventType(eventType);
        record.setTrackableA(a);
        record.setTrackableB(b);
        record.setDistance(event.centerDistance() == null ? null : event.centerDistance().floatValue());
        Point center = midpoint(first, second);
        record.setLon(center == null ? null : center.x());
        record.setLat(center == null ? null : center.y());
        record.setZ(center == null ? null : center.z());
        record.setProperties(properties(event, first, second));
        return record;
    }

    static String dbEventType(CollisionEventType type) {
        return switch (type) {
            case COLLISION_START -> "START";
            case COLLIDING -> "COLLIDING";
            case COLLISION_END -> "END";
        };
    }

    static UUID deterministicId(UUID a, UUID b, String eventType, OffsetDateTime ts) {
        String key = a + "|" + b + "|" + eventType + "|" + ts.toInstant();
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
    }

    private static UUID parseUuid(Collision party) {
        if (party == null || party.id() == null) {
            return null;
        }
        try {
            return UUID.fromString(party.id());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * 事件时间：END 取 {@code end_time}，其余优先 {@code collision_time}。
     *
     * <p>{@code ts} 是分区键且 NOT NULL，所有时间都缺失时退回消费时刻 —— 宁可时间偏一点，
     * 也不要让整批因为一行没有时间而失败。
     */
    private static OffsetDateTime eventTime(CollisionEvent event, OffsetDateTime ingestedAt) {
        if (event.collisionType() == CollisionEventType.COLLISION_END && event.endTime() != null) {
            return event.endTime();
        }
        if (event.collisionTime() != null) {
            return event.collisionTime();
        }
        if (event.startTime() != null) {
            return event.startTime();
        }
        if (event.endTime() != null) {
            return event.endTime();
        }
        return ingestedAt;
    }

    private static Point midpoint(Collision first, Collision second) {
        Point p1 = first.position();
        Point p2 = second.position();
        if (p1 == null || p2 == null) {
            return null;
        }
        return Point.of((p1.x() + p2.x()) / 2, (p1.y() + p2.y()) / 2, (p1.z() + p2.z()) / 2);
    }

    private Map<String, Object> properties(CollisionEvent event, Collision first, Collision second) {
        Map<String, Object> props = new LinkedHashMap<>();
        if (event.startTime() != null) {
            props.put("start_time", event.startTime().toString());
        }
        if (event.endTime() != null) {
            props.put("end_time", event.endTime().toString());
        }
        if (event.collisionTime() != null) {
            props.put("collision_time", event.collisionTime().toString());
        }
        if (event.collisionArea() != null) {
            props.put("collision_area", mapper.convertValue(event.collisionArea(), Object.class));
        }
        props.put("parties", List.of(first.id(), second.id()));
        return props.isEmpty() ? null : props;
    }
}
