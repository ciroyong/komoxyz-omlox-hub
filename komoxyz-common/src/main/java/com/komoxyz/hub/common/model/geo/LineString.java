package com.komoxyz.hub.common.model.geo;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotNull;

/**
 * GeoJSON LineString，用于 {@code CreationParameters.local_coordinates} 与碰撞区域。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record LineString(
        @JsonProperty("type") String type,
        @JsonProperty("coordinates") @NotNull double[][] coordinates) {

    public static final String TYPE = "LineString";

    public LineString {
        if (type == null || type.isBlank()) {
            type = TYPE;
        } else if (!TYPE.equals(type)) {
            throw new IllegalArgumentException("LineString.type must be \"" + TYPE + "\", got: " + type);
        }
        if (coordinates == null || coordinates.length < 2) {
            throw new IllegalArgumentException("LineString.coordinates must contain at least 2 points");
        }
    }
}
