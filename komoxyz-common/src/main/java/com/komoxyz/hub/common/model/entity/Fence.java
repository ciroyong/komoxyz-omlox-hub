package com.komoxyz.hub.common.model.entity;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.komoxyz.hub.common.enums.ElevationRef;
import com.komoxyz.hub.common.model.geo.FenceRegion;

import jakarta.validation.constraints.NotNull;

import java.util.Map;
import java.util.UUID;

/**
 * 规范 {@code Fence}：有 ENTER/EXIT 事件的区域。
 *
 * <p>房间、工位、禁入区都应该建成 Fence —— zone 没有边界多边形，表达不了这些概念。
 *
 * <p>{@code crs} 缺省与 {@code Location.crs} 一致，按 {@code local} 处理（不是 EPSG:4326）；
 * 当 region 是 local 坐标时 {@code zone_id} MUST 存在。
 * 容差参数比 Trackable 多 {@code entry_tolerance}，共 7 个。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Fence(
        @JsonProperty("id") UUID id,
        @JsonProperty("region") @NotNull FenceRegion region,
        @JsonProperty("radius") Double radius,
        @JsonProperty("extrusion") Double extrusion,
        @JsonProperty("floor") Integer floor,
        @JsonProperty("foreign_id") String foreignId,
        @JsonProperty("name") String name,
        @JsonProperty("timeout") Double timeout,
        @JsonProperty("exit_tolerance") Double exitTolerance,
        @JsonProperty("entry_tolerance") Double entryTolerance,
        @JsonProperty("tolerance_timeout") Double toleranceTimeout,
        @JsonProperty("entry_tolerance_timeout") Double entryToleranceTimeout,
        @JsonProperty("exit_delay") Double exitDelay,
        @JsonProperty("entry_delay") Double entryDelay,
        @JsonProperty("crs") String crs,
        @JsonProperty("zone_id") UUID zoneId,
        @JsonProperty("elevation_ref") ElevationRef elevationRef,
        @JsonProperty("properties") Map<String, Object> properties) {

    /** 规范的缺省约定：未声明 crs 视为 local。 */
    public String effectiveCrs() {
        return (crs == null || crs.isBlank()) ? "local" : crs;
    }
}
