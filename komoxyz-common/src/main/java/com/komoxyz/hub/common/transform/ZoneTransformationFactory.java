package com.komoxyz.hub.common.transform;

import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.geo.Point;

import java.util.List;

/**
 * 从 {@link Zone} 推导 {@link ZoneTransformation}，并做穷尽性合法性校验。
 *
 * <p>校验规则（每条非法组合都抛 422，而不是静默降级）：
 * <table>
 *   <tr><td>gcp</td><td>{@code ground_control_points} 与 {@code anchor_ids} 至少一个有内容</td></tr>
 *   <tr><td>benchmark</td><td>{@code surface_projection} 必填；{@code scale_factor} 缺省 1.0，≤0 非法</td></tr>
 *   <tr><td>proximity</td><td>MUST NOT 有 {@code ground_control_points}；{@code position} + {@code radius} 必填</td></tr>
 *   <tr><td>none</td><td>无额外要求</td></tr>
 *   <tr><td>缺省</td><td>有 GCP → gcp；有 position+radius → proximity；否则 none</td></tr>
 * </table>
 */
public final class ZoneTransformationFactory {

    private ZoneTransformationFactory() {
    }

    public static ZoneTransformation of(Zone zone) {
        if (zone == null) {
            throw HubException.unprocessable("zone is required for transformation");
        }
        var declared = zone.transformationType();
        if (declared == null) {
            return infer(zone);
        }
        // 每个 enum 常量都有分支、无 default：新增第五种变换时这里会编译失败，
        // 迫使实现者显式处理，而不是悄悄落到兜底逻辑。
        return switch (declared) {
            case GCP -> gcp(zone);
            case BENCHMARK -> benchmark(zone);
            case PROXIMITY -> proximity(zone);
            case NONE -> new ZoneTransformation.None();
        };
    }

    private static ZoneTransformation infer(Zone zone) {
        if (hasGcp(zone)) {
            return gcp(zone);
        }
        if (zone.position() != null && zone.radius() != null) {
            return proximity(zone);
        }
        return new ZoneTransformation.None();
    }

    private static boolean hasGcp(Zone zone) {
        return (zone.groundControlPoints() != null && !zone.groundControlPoints().isEmpty())
                || (zone.anchorIds() != null && !zone.anchorIds().isEmpty());
    }

    private static ZoneTransformation gcp(Zone zone) {
        if (!hasGcp(zone)) {
            throw HubException.unprocessable(
                    "zone " + zone.id() + " declares gcp transformation but has neither "
                            + "ground_control_points nor anchor_ids");
        }
        List<double[]> points = zone.groundControlPoints() == null
                ? List.of()
                : zone.groundControlPoints().stream().map(double[]::clone).toList();
        List<String> anchors = zone.anchorIds() == null ? List.of() : List.copyOf(zone.anchorIds());
        return new ZoneTransformation.Gcp(points, anchors);
    }

    private static ZoneTransformation benchmark(Zone zone) {
        String projection = zone.surfaceProjection();
        if (projection == null || projection.isBlank()) {
            throw HubException.unprocessable(
                    "zone " + zone.id() + " declares benchmark transformation but surface_projection is missing");
        }
        double scale = zone.scaleFactor() == null ? 1.0 : zone.scaleFactor();
        if (scale <= 0) {
            throw HubException.unprocessable("benchmark scale_factor must be positive, got: " + scale);
        }
        double[] origin = originOf(zone.localOrigin());
        double easting = zone.eastingAngle() == null ? 0.0 : zone.eastingAngle();
        double convergence = zone.meridianConvergence() == null ? 0.0 : zone.meridianConvergence();
        return new ZoneTransformation.Benchmark(projection, origin, easting, convergence, scale);
    }

    private static ZoneTransformation proximity(Zone zone) {
        if (zone.groundControlPoints() != null && !zone.groundControlPoints().isEmpty()) {
            throw HubException.unprocessable(
                    "proximity zone " + zone.id() + " MUST NOT declare ground_control_points");
        }
        if (zone.position() == null) {
            throw HubException.unprocessable("proximity zone " + zone.id() + " requires a position");
        }
        if (zone.radius() == null || zone.radius() <= 0) {
            throw HubException.unprocessable("proximity zone " + zone.id() + " requires a positive radius");
        }
        return new ZoneTransformation.Proximity(zone.position(), zone.radius());
    }

    private static double[] originOf(Point localOrigin) {
        if (localOrigin == null) {
            // 规范未强制 local_origin；缺省为本地原点 (0,0)，与 CreationParameters 的默认值语义一致
            return new double[]{0d, 0d};
        }
        return localOrigin.hasZ()
                ? new double[]{localOrigin.x(), localOrigin.y(), localOrigin.z()}
                : new double[]{localOrigin.x(), localOrigin.y()};
    }
}
