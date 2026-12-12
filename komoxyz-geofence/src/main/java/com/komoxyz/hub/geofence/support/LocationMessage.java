package com.komoxyz.hub.geofence.support;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * {@code hub_location_normalized} 的消息体（只读视图）。
 *
 * <p>为什么不复用 ingest 的 {@code NormalizedLocationMessage}：模块间是单向依赖
 * （common ← 各服务），geofence 不能依赖 komoxyz-ingest。这里是那一份的只读副本，
 * <b>字段必须与 ingest 发送的 JSON 完全对齐</b>（snake_case）。
 *
 * <p>每个字段都带 {@code @JsonAlias}：ingest 现在发的确实是 snake_case，
 * 但历史上出过"生产者用 rocketmq 自带 mapper（camelCase）发 POJO"的事故 ——
 * 那种情况下 alias 能把消息救回来，而不是整条管线静默丢位置。
 *
 * @param wgs84       {@code [lon, lat]} 或 {@code [lon, lat, z]}
 * @param local       原始 local 坐标；非 local 上报时为 null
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

    public boolean hasWgs84() {
        return wgs84 != null && wgs84.length >= 2;
    }

    public boolean hasLocal() {
        return local != null && local.length >= 2;
    }

    /**
     * 第三维（米）；二维位置返回 null。
     *
     * <p><b>不能写成三元表达式</b>：{@code cond ? wgs84[2] : (cond2 ? local[2] : null)}
     * 里的 {@code double} 与 {@code Double} 会触发数值提升，{@code null} 分支被拆箱成
     * {@code double} 直接 NPE（现场实测：所有二维位置全部消费失败并无限重投）。
     */
    public Double altitude() {
        if (hasWgs84() && wgs84.length > 2) {
            return wgs84[2];
        }
        if (hasLocal() && local.length > 2) {
            return local[2];
        }
        return null;
    }
}
