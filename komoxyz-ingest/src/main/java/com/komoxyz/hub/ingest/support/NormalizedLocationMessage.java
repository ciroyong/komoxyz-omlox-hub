package com.komoxyz.hub.ingest.support;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 归一化后的位置消息（投 {@code hub_location_normalized}，也是 {@code loc:latest:*} 的内容）。
 *
 * <p><b>{@code wgs84} 与 {@code local} 必须同时携带</b>：轨迹表既要
 * {@code geom}（wgs84）又要 {@code local_x/y/z}。只存一个会让历史数据无法回溯到标定域坐标。
 *
 * <p>{@code providerType} 存的是 wire 值（{@code uwb}/{@code gps}/...），
 * 不存枚举名 —— 枚举名（如 {@code BLE_AOA}）不是规范值，下游解析会失败。
 *
 * @param wgs84       {@code [lon, lat]} 或 {@code [lon, lat, z]}
 * @param local       原始 local 坐标，非 local 上报时为 null
 * @param trackableId 择优后归属的 trackable，未关联时为 null
 * @param derivedFrom {@code LOCATION} | {@code PROXIMITY}；接近型没有坐标，位置由 zone 补全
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
}
