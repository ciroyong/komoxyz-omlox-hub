package com.komoxyz.hub.common.transform;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.komoxyz.hub.common.enums.TransformationType;
import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.geo.Point;

import java.util.List;

/**
 * zone 的坐标变换策略，用 sealed 建模四种<b>数学上完全不同</b>的实现。
 *
 * <p>为什么 sealed 而不是普通接口 + 工厂 map：新增第五种变换时，所有 {@code switch}
 * 会编译失败，强制补齐分支；普通接口会静默走到 {@code default}。
 */
public sealed interface ZoneTransformation {

    /** 地面控制点仿射（{@code gcp}）：用点位对求解，不依赖投影库。 */
    record Gcp(
            @JsonProperty("ground_control_points") List<double[]> groundControlPoints,
            @JsonProperty("anchor_ids") List<String> anchorIds) implements ZoneTransformation {
        @Override
        public TransformationType type() {
            return TransformationType.GCP;
        }
    }

    /** 测量基准（{@code benchmark}）：投影 + 旋转 + 子午线收敛 + 尺度因子。 */
    record Benchmark(
            @JsonProperty("surface_projection") String surfaceProjection,
            @JsonProperty("local_origin") double[] localOrigin,
            @JsonProperty("easting_angle") double eastingAngle,
            @JsonProperty("meridian_convergence") double meridianConvergence,
            @JsonProperty("scale_factor") double scaleFactor) implements ZoneTransformation {
        @Override
        public TransformationType type() {
            return TransformationType.BENCHMARK;
        }
    }

    /**
     * 接近型（{@code proximity}）：<b>不做任何变换</b>，位置就是 zone 的 position。
     *
     * <p>规范明文：proximity 型 zone MUST NOT 有 {@code ground_control_points}。
     */
    record Proximity(
            @JsonProperty("position") Point position,
            @JsonProperty("radius") double radius) implements ZoneTransformation {
        @Override
        public TransformationType type() {
            return TransformationType.PROXIMITY;
        }
    }

    /** 直通（{@code none}）：坐标已经是最终值。 */
    record None() implements ZoneTransformation {
        @Override
        public TransformationType type() {
            return TransformationType.NONE;
        }
    }

    /** 该策略对应的 {@code transformation_type} wire 值，便于回写/日志。 */
    TransformationType type();

    /**
     * 从 zone 推导策略。缺省（{@code transformation_type} 为 null）时按数据推断：
     * 有 GCP → gcp；有 position+radius → proximity；否则 none。
     */
    static ZoneTransformation of(Zone zone) {
        return ZoneTransformationFactory.of(zone);
    }
}
