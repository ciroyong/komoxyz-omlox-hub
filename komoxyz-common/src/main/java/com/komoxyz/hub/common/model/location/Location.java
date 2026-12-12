package com.komoxyz.hub.common.model.location;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.komoxyz.hub.common.enums.ElevationRef;
import com.komoxyz.hub.common.enums.ProviderType;
import com.komoxyz.hub.common.model.geo.Point;

import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 规范 {@code Location}：一条位置上报。
 *
 * <p><b>{@code crs} 缺省是 {@code local}，不是 {@code EPSG:4326}。</b>规范原文：
 * "If the {@code crs} field is not present, 'local' MUST be assumed as the default."
 * 当成 4326 处理会让未声明 crs 的局部坐标直接落库，数值全错且零报错。
 *
 * <p>{@code source} 是必填 —— 它是解析 zone 的唯一依据（zone_id 或 foreign_id）。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Location(
        @JsonProperty("position") @NotNull Point position,
        @JsonProperty("source") @NotNull String source,
        @JsonProperty("provider_type") @NotNull ProviderType providerType,
        @JsonProperty("provider_id") @NotNull String providerId,
        @JsonProperty("timestamp_generated") OffsetDateTime timestampGenerated,
        @JsonProperty("timestamp_sent") OffsetDateTime timestampSent,
        @JsonProperty("crs") String crs,
        @JsonProperty("associated") Boolean associated,
        @JsonProperty("accuracy") Double accuracy,
        @JsonProperty("floor") Integer floor,
        @JsonProperty("true_heading") Double trueHeading,
        @JsonProperty("magnetic_heading") Double magneticHeading,
        @JsonProperty("heading_accuracy") Double headingAccuracy,
        @JsonProperty("elevation_ref") ElevationRef elevationRef,
        @JsonProperty("speed") Double speed,
        @JsonProperty("course") Double course,
        @JsonProperty("properties") Map<String, Object> properties) {

    /** 规范缺省：未声明 crs 视为 local。 */
    public String effectiveCrs() {
        return (crs == null || crs.isBlank()) ? "local" : crs;
    }
}
