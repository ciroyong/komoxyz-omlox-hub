package com.komoxyz.hub.stream.support;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * {@code hub_location_normalized} 的消息体（只读视图）。
 *
 * <p>为什么不复用 ingest 的 {@code NormalizedLocationMessage}：模块间是单向依赖
 * （common ← 各服务），stream 不能依赖 komoxyz-ingest。这里是那一份的只读副本，
 * <b>字段必须与 ingest 发送的 JSON 完全对齐</b>（snake_case）。
 *
 * <p>每个字段都带 {@code @JsonAlias}：生产者发的是 snake_case，但历史上出过
 * "用 rocketmq 自带 mapper（camelCase）发 POJO"的事故 —— alias 能把那种消息救回来，
 * 而不是整条推送静默消失。
 *
 * @param wgs84       {@code [lon, lat]} 或 {@code [lon, lat, z]}
 * @param local       <b>只在上报本身是 local 时有值</b>；EPSG:* 上报时为 null
 * @param zoneId      ingest 解析出的 zone；解析不到时为 null（此时 local 投影算不出来）
 * @param trackableId 择优后归属的 trackable；未关联时为 null（这类消息没有 motion）
 * @param derivedFrom {@code LOCATION} | {@code PROXIMITY}
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record LocationMessage(
        @JsonProperty("provider_id") @JsonAlias("providerId") String providerId,
        @JsonProperty("provider_type") @JsonAlias("providerType") String providerType,
        @JsonProperty("source") String source,
        @JsonProperty("zone_id") @JsonAlias("zoneId") String zoneId,
        @JsonProperty("trackable_id") @JsonAlias("trackableId") String trackableId,
        @JsonProperty("wgs84") double[] wgs84,
        @JsonProperty("local") double[] local,
        @JsonProperty("original_crs") @JsonAlias("originalCrs") String originalCrs,
        @JsonProperty("timestamp_generated") @JsonAlias("timestampGenerated") OffsetDateTime timestampGenerated,
        @JsonProperty("timestamp_sent") @JsonAlias("timestampSent") OffsetDateTime timestampSent,
        @JsonProperty("accuracy") Double accuracy,
        @JsonProperty("floor") Integer floor,
        @JsonProperty("speed") Double speed,
        @JsonProperty("course") Double course,
        @JsonProperty("properties") Map<String, Object> properties,
        @JsonProperty("elevation_ref") @JsonAlias("elevationRef") String elevationRef,
        @JsonProperty("derived_from") @JsonAlias("derivedFrom") String derivedFrom) {

    /** 归一化消息必须带 wgs84；没有它推不出去（推送的形状就是 wgs84 的 Location）。 */
    public boolean hasWgs84() {
        return wgs84 != null && wgs84.length >= 2;
    }

    public boolean hasLocal() {
        return local != null && local.length >= 2;
    }

    public boolean isProximity() {
        return derivedFrom != null && "PROXIMITY".equalsIgnoreCase(derivedFrom);
    }
}
