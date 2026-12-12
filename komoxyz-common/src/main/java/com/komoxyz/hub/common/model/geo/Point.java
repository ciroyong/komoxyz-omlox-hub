package com.komoxyz.hub.common.model.geo;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotNull;

/**
 * GeoJSON Point。
 *
 * <p>规范要求 {@code type} 恒为 {@code "Point"}，且 {@code coordinates} 是 2 或 3 个数字
 * （{@code [lon, lat]} 或 {@code [lon, lat, z]}）。构造期做校验，避免脏数据流到整条管线。
 *
 * @param type        固定 {@code "Point"}；反序列化时缺省会补齐
 * @param coordinates 经度在前（x=lon, y=lat），与 proj4j、GeoJSON 一致
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Point(
        @JsonProperty("type") String type,
        @JsonProperty("coordinates") @NotNull double[] coordinates) {

    public static final String TYPE = "Point";

    public Point {
        if (type == null || type.isBlank()) {
            type = TYPE;
        } else if (!TYPE.equals(type)) {
            throw new IllegalArgumentException("Point.type must be \"" + TYPE + "\", got: " + type);
        }
        if (coordinates == null || (coordinates.length != 2 && coordinates.length != 3)) {
            throw new IllegalArgumentException("Point.coordinates must have 2 or 3 values");
        }
    }

    public static Point of(double x, double y) {
        return new Point(TYPE, new double[]{x, y});
    }

    public static Point of(double x, double y, double z) {
        return new Point(TYPE, new double[]{x, y, z});
    }

    public double x() {
        return coordinates[0];
    }

    public double y() {
        return coordinates[1];
    }

    public boolean hasZ() {
        return coordinates.length > 2;
    }

    public double z() {
        return hasZ() ? coordinates[2] : 0d;
    }
}
