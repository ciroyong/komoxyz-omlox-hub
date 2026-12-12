package com.komoxyz.hub.ingest.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.komoxyz.hub.common.crs.CrsWhitelist;
import com.komoxyz.hub.common.enums.ProviderType;
import com.komoxyz.hub.common.model.entity.Trackable;
import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.common.model.location.Location;
import com.komoxyz.hub.common.model.location.Proximity;

import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;

/**
 * 规范模型 → 投递消息 / 热态记录。
 *
 * <p><b>为什么用 JsonNode 改写而不是 17 个参数的构造调用</b>：{@link Location} 是
 * 17 个字段的 record，逐个 positional 传参时把 {@code accuracy} 写成 {@code speed}
 * 不会有任何编译错误，只会让围栏的容差判定悄悄换了一个量。这里只改
 * {@code position}/{@code crs}/{@code timestamp_generated} 三个字段，其余原样带走。
 */
@Component
public class NormalizedLocationMapper {

    public static final String DERIVED_LOCATION = "LOCATION";
    public static final String DERIVED_PROXIMITY = "PROXIMITY";

    private final ObjectMapper mapper;

    public NormalizedLocationMapper(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /** 投 {@code hub_location_normalized} 的消息体。 */
    public NormalizedLocationMessage toMessage(Location source, Point wgs84, String crs, Zone zone,
                                               Trackable trackable, OffsetDateTime generated,
                                               String providerTypeWire, String derivedFrom) {
        return new NormalizedLocationMessage(
                source.providerId(),
                providerTypeWire,
                source.source(),
                zone == null || zone.id() == null ? null : zone.id().toString(),
                trackable == null || trackable.id() == null ? null : trackable.id().toString(),
                coordinates(wgs84),
                localCoordinates(source, crs),
                crs,
                generated,
                source.timestampSent(),
                source.accuracy(),
                source.floor(),
                source.speed(),
                source.course(),
                source.properties(),
                source.elevationRef() == null ? null : source.elevationRef().wire(),
                derivedFrom);
    }

    /**
     * 热态记录：与上报同形，但坐标统一成 WGS84。
     *
     * <p>{@code timestamp_generated} 缺失时补成到达时间：下游（geofence 的超时判定、
     * 历史的写入时间）都要求这个字段有值，留 null 会让它们各自补各自的"现在"。
     */
    public Location toHotState(Location source, Point wgs84, OffsetDateTime generated) {
        ObjectNode node = mapper.valueToTree(source);
        node.set("position", mapper.valueToTree(wgs84));
        node.put("crs", CrsWhitelist.WGS84);
        node.put("timestamp_generated", generated.toString());
        return mapper.convertValue(node, Location.class);
    }

    /** proximity 没有坐标，热态要按 zone 的位置现造一条 {@link Location}。 */
    public Location proximityHotState(Proximity source, Point position, ProviderType providerType,
                                      double accuracy, OffsetDateTime generated) {
        ObjectNode node = mapper.createObjectNode();
        node.set("position", mapper.valueToTree(position));
        node.put("source", source.source());
        node.put("provider_type", providerType.wire());
        node.put("provider_id", source.providerId());
        node.put("timestamp_generated", generated.toString());
        if (source.timestampSent() != null) {
            node.put("timestamp_sent", source.timestampSent().toString());
        }
        node.put("crs", CrsWhitelist.WGS84);
        node.put("accuracy", accuracy);
        if (source.properties() != null) {
            node.set("properties", mapper.valueToTree(source.properties()));
        }
        return mapper.convertValue(node, Location.class);
    }

    /** 把路径/MQTT 主题里的 provider_id 写进上报体。 */
    public Location withProviderId(Location source, String providerId) {
        if (providerId == null || providerId.equals(source.providerId())) {
            return source;
        }
        ObjectNode node = mapper.valueToTree(source);
        node.put("provider_id", providerId);
        return mapper.convertValue(node, Location.class);
    }

    /** @see #withProviderId(Location, String) */
    public Proximity withProviderId(Proximity source, String providerId) {
        if (providerId == null || providerId.equals(source.providerId())) {
            return source;
        }
        ObjectNode node = mapper.valueToTree(source);
        node.put("provider_id", providerId);
        return mapper.convertValue(node, Proximity.class);
    }

    private static double[] coordinates(Point point) {
        if (point == null) {
            return null;
        }
        return point.hasZ()
                ? new double[]{point.x(), point.y(), point.z()}
                : new double[]{point.x(), point.y()};
    }

    /** 只有 local 上报才有可回溯的局部坐标；EPSG:* 直接投的话没有"原始 local"。 */
    private static double[] localCoordinates(Location source, String crs) {
        if (source.position() == null || crs == null || !CrsWhitelist.LOCAL.equalsIgnoreCase(crs.trim())) {
            return null;
        }
        return coordinates(source.position());
    }

    /** 便于消息接收方按需读取原始 properties（不参与择优）。 */
    public JsonNode toJson(NormalizedLocationMessage message) {
        return mapper.valueToTree(message);
    }
}
