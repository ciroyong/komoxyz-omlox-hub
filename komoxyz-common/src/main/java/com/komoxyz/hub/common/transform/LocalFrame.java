package com.komoxyz.hub.common.transform;

import com.komoxyz.hub.common.crs.CrsException;
import com.komoxyz.hub.common.model.geo.Point;

/**
 * 局部平面坐标系（{@code CreationParameters}）到 WGS84 的一次性换算。
 *
 * <p>与 {@link BenchmarkTransform} 的区别：这里没有 {@code surface_projection}，
 * 用的是"以 {@code global_reference} 为原点的切平面"近似 —— 每度 111320 m，
 * 经度按 {@code cos(latRef)} 收缩。几公里以内的场地误差在厘米级；
 * 跨度到几十公里会明显偏，那种场景必须用 {@code benchmark} zone。
 *
 * <p>参数语义：
 * <ul>
 *   <li>{@code global_reference}：本地参考点的 WGS84 坐标，<b>必需</b></li>
 *   <li>{@code local_reference}：参考点的本地坐标，缺省 {@code (0,0)}</li>
 *   <li>{@code rotation}：几何旋转角（度）。{@code 90} 表示本地 {@code +x} 轴指向正北，
 *       与 {@link BenchmarkTransform} 使用同一套旋转矩阵方向</li>
 *   <li>{@code meridian_convergence}：子午线收敛角（度），叠加在 {@code rotation} 上，
 *       即 {@code θ = rotation + meridian_convergence}</li>
 * </ul>
 */
public final class LocalFrame {

    /** 每度对应的米数。经度方向另乘 {@code cos(latRef)}。 */
    private static final double METERS_PER_DEGREE = 111_320d;

    private final AffineTransform2D affine;

    private LocalFrame(AffineTransform2D affine) {
        this.affine = affine;
    }

    public static LocalFrame of(Point globalReference, Point localReference,
                                Double rotationDegrees, Double meridianConvergenceDegrees) {
        if (globalReference == null) {
            throw CrsException.unprocessable("global_reference is required to build a local frame");
        }
        double latRef = globalReference.y();
        if (!Double.isFinite(globalReference.x()) || !Double.isFinite(latRef)) {
            throw CrsException.unprocessable("global_reference must have finite coordinates");
        }
        double lonScale = Math.cos(Math.toRadians(latRef));
        if (lonScale < 1e-9) {
            // 极点附近经度收缩到 0，任何经度都算同一个点，没有可用的局部坐标系
            throw CrsException.unprocessable("global_reference latitude " + latRef
                    + " is too close to a pole for a local frame");
        }

        double theta = Math.toRadians(zeroIfNull(rotationDegrees) + zeroIfNull(meridianConvergenceDegrees));
        double cos = Math.cos(theta);
        double sin = Math.sin(theta);
        double rx = localReference == null ? 0d : localReference.x();
        double ry = localReference == null ? 0d : localReference.y();

        // 位移分量为 east = cos·dx - sin·dy、north = sin·dx + cos·dy（dx/dy 已扣掉 local_reference）
        AffineTransform2D affine = new AffineTransform2D(
                cos / METERS_PER_DEGREE,
                -sin / METERS_PER_DEGREE,
                (sin * ry - cos * rx) / METERS_PER_DEGREE,
                sin / METERS_PER_DEGREE,
                cos / METERS_PER_DEGREE,
                -(sin * rx + cos * ry) / METERS_PER_DEGREE,
                globalReference.x(), latRef, lonScale,
                0d, 0);
        return new LocalFrame(affine);
    }

    /** local → WGS84，返回二维点。 */
    public Point toWgs84(double localX, double localY) {
        double[] lonLat = affine.localToWgs84(localX, localY);
        return Point.of(lonLat[0], lonLat[1]);
    }

    /** local → WGS84，保留第三维；{@code z} 为 null 时退化为二维。 */
    public Point toWgs84(double localX, double localY, Double z) {
        double[] lonLat = affine.localToWgs84(localX, localY);
        return z == null ? Point.of(lonLat[0], lonLat[1]) : Point.of(lonLat[0], lonLat[1], z);
    }

    private static double zeroIfNull(Double value) {
        return value == null ? 0d : value;
    }
}
