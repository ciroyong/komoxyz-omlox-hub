package com.komoxyz.hub.stream.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.komoxyz.hub.common.crs.CrsService;
import com.komoxyz.hub.common.crs.CrsWhitelist;
import com.komoxyz.hub.common.enums.ElevationRef;
import com.komoxyz.hub.common.enums.ProviderType;
import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.event.CollisionEvent;
import com.komoxyz.hub.common.model.event.FenceEvent;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.common.model.location.Location;
import com.komoxyz.hub.common.model.location.TrackableMotion;
import com.komoxyz.hub.stream.support.LocationMessage;
import com.komoxyz.hub.stream.support.TopicNames;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;

/**
 * 按订阅的 {@code crs} 投影，并负责把归一化消息变成规范的 {@link Location}。
 *
 * <p><b>投影是订阅级的，必须每个订阅独立算</b>：同一条位置可能同时被三个订阅消费，
 * 分别要 {@code local} / {@code EPSG:4326} / {@code EPSG:32632}。算一次复用给多个订阅，
 * 就会把某个 CRS 的数字发给要另一个 CRS 的客户端 —— 客户端不会报错，只会把点画到海里。
 *
 * <p>四种载荷的差别（必须体现在实现里）：
 * <table>
 *   <tr><th>载荷</th><th>投影</th></tr>
 *   <tr><td>{@code Location}</td><td>按订阅 CRS 重算 position</td></tr>
 *   <tr><td>{@code TrackableMotion}</td><td>只投其中的 {@code location}</td></tr>
 *   <tr><td>{@code FenceEvent}</td><td>不投 —— 事件体里根本没有坐标</td></tr>
 *   <tr><td>{@code CollisionEvent}</td><td>只支持 {@code EPSG:4326}，其它 CRS 拒绝：碰撞几何
 *       （{@code collision_area} / 多边形）没有 zone 无法反投影，半投比不投更糟</td></tr>
 * </table>
 *
 * <p><b>{@code crs} 缺省的语义</b>：位置类订阅缺省 {@code local}（规范里 {@code Location.crs}
 * 的缺省值就是 local，不是 4326）；碰撞事件缺省 {@code EPSG:4326}（事件体里没有 source，
 * 算不出 local，硬套 local 只能编一组坐标出来）。
 */
public final class CrsProjector {

    private static final Logger log = LoggerFactory.getLogger(CrsProjector.class);

    private final CrsService crsService;
    private final ZoneResolver zones;
    private final ObjectMapper mapper;

    public CrsProjector(CrsService crsService, ZoneResolver zones, ObjectMapper mapper) {
        this.crsService = crsService;
        this.zones = zones;
        this.mapper = mapper;
    }

    /**
     * 这条消息的 zone。
     *
     * <p>先用消息里已经解析好的 {@code zone_id}（ingest 算过一遍，命中率最高），
     * 没有再按 {@code source} 解析。两者都不行时返回 null —— 调用方据此决定
     * "能不能投 local"，而不是在这里抛异常：不是每个订阅都需要 zone。
     */
    public Zone zoneFor(LocationMessage message) {
        if (message.zoneId() != null && !message.zoneId().isBlank()) {
            Zone byId = zones.resolve(message.zoneId()).orElse(null);
            if (byId != null) {
                return byId;
            }
        }
        return zones.resolve(message.source()).orElse(null);
    }

    /** 订阅生效的 CRS：{@code crs} 参数优先，其次按 topic 的缺省语义。 */
    public String effectiveCrs(Subscription subscription) {
        String declared = subscription.param(SubscriptionFilter.PARAM_CRS);
        if (declared != null && !declared.isBlank()) {
            return declared.trim();
        }
        return TopicNames.WS_COLLISION_EVENTS.equals(subscription.topic()) ? CrsWhitelist.WGS84 : "local";
    }

    /**
     * 归一化消息 → 规范 {@link Location}（position 是 wgs84，crs 显式标注）。
     *
     * <p>用 ObjectNode 拼而不是 17 个位置参数的构造调用：那个 record 里
     * {@code accuracy} 与 {@code speed} 都是 {@code Double}，写反了照样编译通过。
     */
    public Location baseLocation(LocationMessage message) {
        if (!message.hasWgs84()) {
            throw new ProjectionUnavailableException(
                    "location without wgs84 coordinates cannot be broadcast (provider " + message.providerId() + ")");
        }
        ObjectNode node = mapper.createObjectNode();
        node.set("position", mapper.valueToTree(pointOf(message.wgs84())));
        node.put("source", message.source());
        ProviderType providerType = providerTypeOf(message.providerType());
        if (providerType != null) {
            node.put("provider_type", providerType.wire());
        }
        node.put("provider_id", message.providerId());
        putTimestamp(node, "timestamp_generated", message.timestampGenerated());
        putTimestamp(node, "timestamp_sent", message.timestampSent());
        node.put("crs", CrsWhitelist.WGS84);
        putIfPresent(node, "accuracy", message.accuracy());
        putIfPresent(node, "floor", message.floor());
        putIfPresent(node, "speed", message.speed());
        putIfPresent(node, "course", message.course());
        ElevationRef elevationRef = elevationRefOf(message.elevationRef());
        if (elevationRef != null) {
            node.put("elevation_ref", elevationRef.wire());
        }
        if (message.properties() != null) {
            node.set("properties", mapper.valueToTree(message.properties()));
        }
        return mapper.convertValue(node, Location.class);
    }

    /**
     * 按订阅投影。
     *
     * @param zone 这条消息的 zone；{@code null} 表示未标定（只要订阅不要 local 就还能投）
     * @throws ProjectionUnavailableException 该订阅这一帧投不出来（跳过它，不中断广播）
     */
    public Object project(Subscription subscription, Object payload, LocationMessage source, Zone zone) {
        String target = effectiveCrs(subscription);
        if (payload instanceof Location location) {
            return projectTo(location, source, target, zone);
        }
        if (payload instanceof TrackableMotion motion) {
            Location projected = projectTo(motion.location(), source, target, zone);
            return new TrackableMotion(motion.id(), motion.name(), motion.extrusion(),
                    motion.geometry(), projected, motion.properties());
        }
        if (payload instanceof CollisionEvent event) {
            return projectCollision(event, target);
        }
        if (payload instanceof FenceEvent) {
            return payload;
        }
        return payload;
    }

    /**
     * 把一个 {@link Location} 投到目标 CRS。
     *
     * <p>MQTT 侧没有订阅，投影目标是固定的（{@code local} / {@code EPSG:4326}），
     * 所以单独暴露出来，而不是让 MQTT 也去造一个假订阅。
     *
     * @param target {@code local} 或白名单内的 {@code EPSG:*}；空串按 {@code local}
     */
    public Location projectTo(Location base, LocationMessage source, String target, Zone zone) {
        if (isLocal(target)) {
            return relocate(base, localPosition(base, source, zone), "local");
        }
        if (isWgs84(target)) {
            return relocate(base, base.position(), CrsWhitelist.WGS84);
        }
        return relocate(base, crsService.project(base.position(), target), target);
    }

    /**
     * local 坐标：<b>优先用上报时的原始 local</b>。
     *
     * <p>上报本来就是 local 时，wgs84 是算出来的，再反算回去会带一次往返误差
     * （仿射求逆不是无损的）。原始值就在消息里，没有理由丢掉它。
     */
    private Point localPosition(Location base, LocationMessage source, Zone zone) {
        if (source.hasLocal()) {
            return pointOf(source.local());
        }
        if (zone == null) {
            throw new ProjectionUnavailableException(
                    "subscription requires crs 'local' but source '" + source.source()
                            + "' is not calibrated (no zone): wgs84 position withheld rather than mislabeled");
        }
        return crsService.toLocal(base.position(), zone);
    }

    private CollisionEvent projectCollision(CollisionEvent event, String target) {
        if (isWgs84(target)) {
            return event;
        }
        throw new ProjectionUnavailableException(
                "collision_events are published in " + CrsWhitelist.WGS84 + " only (requested " + target
                        + "): collision geometry cannot be re-projected without a zone");
    }

    /**
     * 位置 → {@link TrackableMotion}。<b>没有关联 trackable 时返回 null</b>，
     * 不用随机 UUID 造一个客户端看不到的假对象。
     *
     * <p>{@code geometry} / {@code name} / {@code extrusion} 属于 trackable 元数据，
     * 本服务不缓存 entity 档案（T06 §11 落地记录为此写明取舍）：这条通道的语义是
     * "谁在哪"，而不是"它的形状长什么样"。
     */
    public TrackableMotion motionOf(LocationMessage message, Location location) {
        if (message.trackableId() == null || message.trackableId().isBlank()) {
            return null;
        }
        UUID trackableId;
        try {
            trackableId = UUID.fromString(message.trackableId());
        } catch (IllegalArgumentException e) {
            log.debug("trackable_id '{}' is not a uuid, no motion emitted", message.trackableId());
            return null;
        }
        return new TrackableMotion(trackableId, null, null, null, location, null);
    }

    private Location relocate(Location base, Point position, String crs) {
        ObjectNode node = mapper.valueToTree(base);
        node.set("position", mapper.valueToTree(position));
        node.put("crs", crs);
        return mapper.convertValue(node, Location.class);
    }

    private static Point pointOf(double[] coordinates) {
        return coordinates.length > 2
                ? Point.of(coordinates[0], coordinates[1], coordinates[2])
                : Point.of(coordinates[0], coordinates[1]);
    }

    private static boolean isLocal(String crs) {
        return crs == null || crs.isBlank() || "local".equalsIgnoreCase(crs.trim());
    }

    private static boolean isWgs84(String crs) {
        return CrsWhitelist.WGS84.equalsIgnoreCase(crs == null ? "" : crs.trim());
    }

    private static ProviderType providerTypeOf(String wire) {
        if (wire == null || wire.isBlank()) {
            return null;
        }
        try {
            return ProviderType.from(wire);
        } catch (IllegalArgumentException e) {
            log.debug("unknown provider_type '{}', omitted from payload", wire);
            return null;
        }
    }

    private static ElevationRef elevationRefOf(String wire) {
        if (wire == null || wire.isBlank()) {
            return null;
        }
        try {
            return ElevationRef.from(wire);
        } catch (IllegalArgumentException e) {
            log.debug("unknown elevation_ref '{}', omitted from payload", wire);
            return null;
        }
    }

    private static void putTimestamp(ObjectNode node, String field, java.time.OffsetDateTime value) {
        if (value != null) {
            node.put(field, value.toString());
        }
    }

    private static void putIfPresent(ObjectNode node, String field, Number value) {
        if (value != null) {
            node.put(field, value.doubleValue());
        }
    }
}
