package com.komoxyz.hub.common.model.location;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.common.model.geo.Polygon;

import jakarta.validation.constraints.NotNull;

/**
 * 规范 {@code Collision}：碰撞事件里的一方。
 *
 * <p>{@code object_type} 在规范里是单值枚举 {@code ['trackable']}，没有第二种取值，
 * 用 {@link String} 承载并在服务端校验，避免为一个常量再造一个枚举。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Collision(
        @JsonProperty("id") @NotNull String id,
        @JsonProperty("object_type") @NotNull String objectType,
        @JsonProperty("position") Point position,
        @JsonProperty("geometry") Polygon geometry,
        @JsonProperty("floor") Integer floor) {
}
