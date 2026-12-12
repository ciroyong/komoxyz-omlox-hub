package com.komoxyz.hub.common.model.geo;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotNull;

/**
 * GeoJSON Polygon。
 *
 * <p>{@code coordinates} 形状是 {@code [ring][vertex][x|y|z]}，外环逆时针、内环顺时针。
 * 本类只做结构校验，射线法判定在 geofence 模块。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Polygon(
        @JsonProperty("type") String type,
        @JsonProperty("coordinates") @NotNull double[][][] coordinates) {

    public static final String TYPE = "Polygon";

    public Polygon {
        if (type == null || type.isBlank()) {
            type = TYPE;
        } else if (!TYPE.equals(type)) {
            throw new IllegalArgumentException("Polygon.type must be \"" + TYPE + "\", got: " + type);
        }
        if (coordinates == null || coordinates.length == 0) {
            throw new IllegalArgumentException("Polygon.coordinates must contain at least one ring");
        }
        for (double[][] ring : coordinates) {
            if (ring == null || ring.length < 4) {
                // GeoJSON 要求环闭合，最少 4 个顶点（首尾相同）
                throw new IllegalArgumentException("Polygon ring must have at least 4 vertices (closed ring)");
            }
        }
    }

    /** 外环顶点数，用于围栏面积/复杂度估算。 */
    public int outerRingSize() {
        return coordinates[0].length;
    }
}
