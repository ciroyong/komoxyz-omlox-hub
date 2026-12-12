package com.komoxyz.hub.common.model.entity;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.komoxyz.hub.common.enums.TrackableType;
import com.komoxyz.hub.common.model.geo.Polygon;
import com.komoxyz.hub.common.model.rule.RuleSet;

import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 规范 {@code Trackable}：被追踪对象。
 *
 * <p>{@code type} 只有 {@code omlox} / {@code virtual}；人/车/资产等业务类型放 {@code properties}，
 * 不要扩展枚举。{@code virtual} 表示"无物理唯一标识的逻辑身份"，不是融合结果。
 *
 * <p>注意容差参数只有 6 个（没有 {@code entry_tolerance}，那是 {@code Fence} 独有的）。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Trackable(
        @JsonProperty("id") UUID id,
        @JsonProperty("type") @NotNull TrackableType type,
        @JsonProperty("name") String name,
        @JsonProperty("geometry") Polygon geometry,
        @JsonProperty("extrusion") Double extrusion,
        @JsonProperty("location_providers") List<String> locationProviders,
        @JsonProperty("fence_timeout") Double fenceTimeout,
        @JsonProperty("exit_tolerance") Double exitTolerance,
        @JsonProperty("tolerance_timeout") Double toleranceTimeout,
        @JsonProperty("entry_tolerance_timeout") Double entryToleranceTimeout,
        @JsonProperty("exit_delay") Double exitDelay,
        @JsonProperty("entry_delay") Double entryDelay,
        @JsonProperty("radius") Double radius,
        @JsonProperty("calculate_collisions") Boolean calculateCollisions,
        @JsonProperty("properties") Map<String, Object> properties,
        @JsonProperty("locating_rules") RuleSet locatingRules,
        @JsonProperty("parent") UUID parent,
        @JsonProperty("children") List<UUID> children) {

    public boolean collisionsEnabled() {
        return Boolean.TRUE.equals(calculateCollisions);
    }
}
