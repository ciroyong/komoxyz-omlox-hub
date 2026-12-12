package com.komoxyz.hub.common.model.entity;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.komoxyz.hub.common.enums.TransformationType;
import com.komoxyz.hub.common.enums.ZoneType;
import com.komoxyz.hub.common.model.geo.Point;

import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 规范 {@code Zone}：一次设站 + 一次标定 = 坐标变换的有效域。
 *
 * <p><b>zone 不是房间/区域</b>，它没有边界多边形。房间、工位、禁入区一律用 {@code Fence}。
 *
 * <p>字段来源：{@code docs/spec/deephub_openapi.json#/components/schemas/Zone}（27 个属性）。
 * 几处规范未声明类型但实际可用的：
 * <ul>
 *   <li>{@code position} / {@code local_origin}：规范写 {@code type=None}，实际是 {@link Point}</li>
 *   <li>{@code ground_control_points}：{@code List<double[]>}，每个元素 {@code [lon, lat, localX, localY]}</li>
 * </ul>
 *
 * <p>{@code id} 在本类上不加 {@code @NotNull}：规范允许创建时不带 id 由服务端生成，
 * 加必填校验会让合法的 POST 直接 400。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Zone(
        @JsonProperty("id") UUID id,
        @JsonProperty("foreign_id") String foreignId,
        @JsonProperty("position") Point position,
        @JsonProperty("radius") Double radius,
        @JsonProperty("ground_control_points") List<double[]> groundControlPoints,
        @JsonProperty("incomplete_configuration") Boolean incompleteConfiguration,
        @JsonProperty("measurement_timestamp") OffsetDateTime measurementTimestamp,
        @JsonProperty("type") @NotNull ZoneType type,
        @JsonProperty("transformation_type") TransformationType transformationType,
        @JsonProperty("site") String site,
        @JsonProperty("building") String building,
        @JsonProperty("floor") Integer floor,
        @JsonProperty("need_transformation") Boolean needTransformation,
        @JsonProperty("name") String name,
        @JsonProperty("description") String description,
        @JsonProperty("address") String address,
        @JsonProperty("properties") Map<String, Object> properties,
        @JsonProperty("wgs84_height") Double wgs84Height,
        @JsonProperty("easting_angle") Double eastingAngle,
        @JsonProperty("meridian_convergence") Double meridianConvergence,
        @JsonProperty("scale_factor") Double scaleFactor,
        @JsonProperty("local_origin") Point localOrigin,
        @JsonProperty("surface_projection") String surfaceProjection,
        @JsonProperty("sqm") Double sqm,
        @JsonProperty("anchor_ids") List<String> anchorIds,
        @JsonProperty("parent") UUID parent,
        @JsonProperty("children") List<UUID> children) {

    /** 规范缺省：{@code need_transformation} 未给时按需要变换处理（local 坐标是常态）。 */
    public boolean needsTransformation() {
        return needTransformation == null || needTransformation;
    }
}
