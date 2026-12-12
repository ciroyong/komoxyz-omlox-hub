package com.komoxyz.hub.common.model.creation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.komoxyz.hub.common.model.geo.LineString;
import com.komoxyz.hub.common.model.geo.Point;

import java.util.UUID;

/**
 * 规范 {@code CreationParameters}：创建几何时用过的参数快照。
 *
 * <p>用于 {@code GET /zones/{id}/createfence}、{@code POST /fences/fromlocal} 这类
 * "把 local 几何搬到地理坐标"的操作；它不是实体本身的一部分。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CreationParameters(
        @JsonProperty("global_reference") Point globalReference,
        @JsonProperty("local_coordinates") LineString localCoordinates,
        @JsonProperty("creation_type") String creationType,
        @JsonProperty("local_reference") Point localReference,
        @JsonProperty("rotation") Double rotation,
        @JsonProperty("meridian_convergence") Double meridianConvergence,
        @JsonProperty("radius") Double radius,
        @JsonProperty("zone_id") UUID zoneId) {
}
