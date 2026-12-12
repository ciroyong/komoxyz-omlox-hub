package com.komoxyz.hub.common.transform;

import com.komoxyz.hub.common.crs.CrsException;
import com.komoxyz.hub.common.model.geo.Point;

/**
 * {@code benchmark} 型 zone 的变换：投影 → 平移 → 旋转 → 缩放。
 *
 * <p>参数语义（规范原文）：
 * <ul>
 *   <li>{@code surface_projection}：局部平面所用投影（如 {@code EPSG:32632}）</li>
 *   <li>{@code local_origin}：基准点在<b>该投影</b>下的坐标 {@code [easting, northing]}</li>
 *   <li>{@code easting_angle}：从栅格北到真北的顺时针夹角（度）</li>
 *   <li>{@code meridian_convergence}：子午线收敛角（度），叠加在旋转角上</li>
 *   <li>{@code scale_factor}：局部尺度因子，缺省 1</li>
 * </ul>
 *
 * <p>旋转角取 {@code θ = easting_angle - meridian_convergence}。
 * 正/反变换严格互逆（单测断言往返误差 &lt; 1e-6 度）。
 */
public final class BenchmarkTransform {

    private final String surfaceProjection;
    private final double originEasting;
    private final double originNorthing;
    private final double thetaRadians;
    private final double scaleFactor;
    private final ProjectionSupport projections;

    public BenchmarkTransform(ZoneTransformation.Benchmark params, ProjectionSupport projections) {
        if (params.surfaceProjection() == null || params.surfaceProjection().isBlank()) {
            throw CrsException.unprocessable("benchmark zone requires surface_projection");
        }
        if (!(params.scaleFactor() > 0)) {
            throw CrsException.unprocessable("benchmark scale_factor must be positive, got: " + params.scaleFactor());
        }
        double[] origin = params.localOrigin();
        if (origin == null || origin.length < 2) {
            throw CrsException.unprocessable("benchmark zone requires local_origin");
        }
        this.surfaceProjection = params.surfaceProjection();
        this.originEasting = origin[0];
        this.originNorthing = origin[1];
        this.thetaRadians = Math.toRadians(params.eastingAngle() - params.meridianConvergence());
        this.scaleFactor = params.scaleFactor();
        this.projections = projections;
    }

    /** local → WGS84。 */
    public Point toWgs84(Point local) {
        double e = local.x() * scaleFactor;
        double n = local.y() * scaleFactor;
        double cos = Math.cos(thetaRadians);
        double sin = Math.sin(thetaRadians);
        double easting = originEasting + e * cos - n * sin;
        double northing = originNorthing + e * sin + n * cos;
        double[] lonLat = projections.unprojectToWgs84(easting, northing, surfaceProjection);
        return local.hasZ() ? Point.of(lonLat[0], lonLat[1], local.z()) : Point.of(lonLat[0], lonLat[1]);
    }

    /** WGS84 → local。 */
    public Point toLocal(Point wgs84) {
        double[] projected = projections.projectFromWgs84(wgs84.x(), wgs84.y(), surfaceProjection);
        double dE = projected[0] - originEasting;
        double dN = projected[1] - originNorthing;
        double cos = Math.cos(thetaRadians);
        double sin = Math.sin(thetaRadians);
        double e = dE * cos + dN * sin;
        double n = -dE * sin + dN * cos;
        double x = e / scaleFactor;
        double y = n / scaleFactor;
        return wgs84.hasZ() ? Point.of(x, y, wgs84.z()) : Point.of(x, y);
    }
}
