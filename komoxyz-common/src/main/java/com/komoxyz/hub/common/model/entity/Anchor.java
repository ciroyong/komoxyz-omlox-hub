package com.komoxyz.hub.common.model.entity;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.komoxyz.hub.common.model.geo.Point;

import jakarta.validation.constraints.NotNull;

import java.util.Map;
import java.util.UUID;

/**
 * 规范 {@code Anchor}：固定安装的基站/参考点。
 *
 * <p>{@code id} 是 {@code String} 而不是 UUID —— 规范里它是 MAC 地址。
 *
 * <p>关键语义：当 anchor 同时具备 {@code local_position} 与 {@code georeferenced_position}
 * 时，它<b>自动成为所属 zone 的 GCP</b>，不需要手工填 {@code ground_control_points}。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Anchor(
        @JsonProperty("id") @NotNull String id,
        @JsonProperty("name") String name,
        @JsonProperty("zone_id") UUID zoneId,
        @JsonProperty("local_position") Point localPosition,
        @JsonProperty("georeferenced_position") Point georeferencedPosition,
        @JsonProperty("local_azimuth_angle") Double localAzimuthAngle,
        @JsonProperty("global_azimuth_angle") Double globalAzimuthAngle,
        @JsonProperty("elevation_angle") Double elevationAngle,
        @JsonProperty("properties") Map<String, Object> properties) {

    /** 是否可作为 GCP 使用：双坐标齐备才算，缺一半的 anchor 静默跳过而不是报错。 */
    public boolean hasCompleteCoordinates() {
        return localPosition != null && georeferencedPosition != null;
    }
}
