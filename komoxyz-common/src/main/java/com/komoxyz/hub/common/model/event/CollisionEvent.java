package com.komoxyz.hub.common.model.event;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.komoxyz.hub.common.enums.CollisionEventType;
import com.komoxyz.hub.common.model.location.Collision;

import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * 规范 {@code CollisionEvent}：碰撞开始/持续/结束。
 *
 * <p>{@code collisions} 必须是<b>两个</b>对象（规范明文），校验放在 service 层；
 * 第一个是"发起方"，顺序有意义，不能排序。
 *
 * <p>{@code collision_area} 规范是 {@code oneOf(LineString, Point)}，用 {@link JsonNode}
 * 透传原始结构 —— 这里不参与任何计算，只做转发。
 * {@code center_distance} 规范未声明类型，实际是米制距离（{@link Double}）。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CollisionEvent(
        @JsonProperty("id") @NotNull UUID id,
        @JsonProperty("collision_type") @NotNull CollisionEventType collisionType,
        @JsonProperty("start_time") OffsetDateTime startTime,
        @JsonProperty("end_time") OffsetDateTime endTime,
        @JsonProperty("collision_time") OffsetDateTime collisionTime,
        @JsonProperty("collisions") @NotNull List<Collision> collisions,
        @JsonProperty("collision_area") JsonNode collisionArea,
        @JsonProperty("center_distance") Double centerDistance) {
}
