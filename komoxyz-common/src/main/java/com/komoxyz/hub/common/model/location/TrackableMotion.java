package com.komoxyz.hub.common.model.location;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.komoxyz.hub.common.model.geo.Polygon;

import jakarta.validation.constraints.NotNull;

import java.util.Map;
import java.util.UUID;

/**
 * 规范 {@code TrackableMotion}：trackable 的位置 + 形状更新。
 *
 * <p>与 {@code Location} 的差别：这里带的是 trackable 的几何（可能由 radius 生成），
 * 用于碰撞检测与可视化，不是原始上报。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TrackableMotion(
        @JsonProperty("id") @NotNull UUID id,
        @JsonProperty("name") String name,
        @JsonProperty("extrusion") Double extrusion,
        @JsonProperty("geometry") Polygon geometry,
        @JsonProperty("location") @NotNull Location location,
        @JsonProperty("properties") Map<String, Object> properties) {
}
