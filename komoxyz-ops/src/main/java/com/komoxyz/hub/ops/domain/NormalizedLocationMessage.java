package com.komoxyz.hub.ops.domain;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 投给 {@code hub_location_normalized} 的归一化位置消息。
 *
 * <p>字段必须与 ingest 的 {@code NormalizedLocationMessage} <b>逐字段一致</b>：
 * geofence / history / stream 都用它反序列化，少一个字段或多一个都会让消费端拿到 null
 * 或直接解析失败。ops 不依赖 ingest 模块，所以这里保留一份镜像记录——它是对外契约，
 * 不是内部 DTO。
 *
 * <p>{@code wgs84} 与 {@code local} 同时携带：历史表既要 {@code geom} 又要
 * {@code local_x/y/z}，只存一个会让数据无法回溯到标定域坐标。
 *
 * @param wgs84       {@code [lon, lat]}
 * @param local       原始 local 坐标（Cisco 楼层平面）{@code [x, y]}
 * @param derivedFrom {@code LOCATION} | {@code PROXIMITY}
 */
public record NormalizedLocationMessage(
        String providerId,
        String providerType,
        String source,
        String zoneId,
        String trackableId,
        double[] wgs84,
        double[] local,
        String originalCrs,
        OffsetDateTime timestampGenerated,
        OffsetDateTime timestampSent,
        Double accuracy,
        Integer floor,
        Double speed,
        Double course,
        Map<String, Object> properties,
        String elevationRef,
        String derivedFrom) {

    public static final String DERIVED_LOCATION = "LOCATION";
}
