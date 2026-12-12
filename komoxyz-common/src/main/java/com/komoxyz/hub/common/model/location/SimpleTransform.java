package com.komoxyz.hub.common.model.location;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.komoxyz.hub.common.model.geo.Point;

import jakarta.validation.constraints.NotNull;

/**
 * 规范 {@code SimpleTransform}：zone 变换接口的响应（{@code GET /zones/{id}/transform}）。
 *
 * <p>{@code source} 是被使用的 zone id，{@code crs} 是结果坐标的投影标识。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SimpleTransform(
        @JsonProperty("position") @NotNull Point position,
        @JsonProperty("source") String source,
        @JsonProperty("crs") String crs) {
}
