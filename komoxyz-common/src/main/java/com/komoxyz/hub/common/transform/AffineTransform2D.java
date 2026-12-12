package com.komoxyz.hub.common.transform;

import com.komoxyz.hub.common.error.HubException;

/**
 * 2D 仿射变换 {@code lon = a·lx + b·ly + c}，{@code lat = d·lx + e·ly + f}。
 *
 * <p>为什么带 {@code lonRef} / {@code latRef} / {@code lonScale}：直接对经纬度做仿射，
 * 经度方向会多出 {@code cos φ} 的比例失真（纬度 30°–60° 的场地误差可观）。
 * 求解与使用都在"平移 + 经度按 cos φ 缩放"后的空间里进行，输出时再还原。
 *
 * @param a              local x → 经度方向的系数（已含 cos φ 缩放）
 * @param b              local y → 经度方向的系数
 * @param c              经度方向平移
 * @param d              local x → 纬度方向的系数
 * @param e              local y → 纬度方向的系数
 * @param f              纬度方向平移
 * @param lonRef         参考经度（控制点质心）
 * @param latRef         参考纬度（控制点质心）
 * @param lonScale       {@code cos(latRef)}，经度归一化因子
 * @param residualRms    控制点残差 RMS（米），标定质量指标，输出到 {@code /health/zones/{id}}
 * @param controlPointCount 参与求解的控制点数量
 */
public record AffineTransform2D(
        double a, double b, double c,
        double d, double e, double f,
        double lonRef, double latRef, double lonScale,
        double residualRms, int controlPointCount) {

    /** 每度纬度约 111.32 km；用于把残差从"度"换算成米。 */
    private static final double METERS_PER_DEGREE = 111_320d;

    /** local → WGS84，返回 {@code [lon, lat]}。 */
    public double[] localToWgs84(double lx, double ly) {
        double bx = a * lx + b * ly + c;
        double by = d * lx + e * ly + f;
        return new double[]{lonRef + bx / lonScale, latRef + by};
    }

    /** WGS84 → local，返回 {@code [lx, ly]}。参数矩阵奇异时抛 422（说明标定不可逆）。 */
    public double[] wgs84ToLocal(double lon, double lat) {
        double bx = (lon - lonRef) * lonScale - c;
        double by = (lat - latRef) - f;
        double det = a * e - b * d;
        double scale = Math.max(Math.abs(a * e), Math.abs(b * d));
        if (scale == 0 || Math.abs(det) <= 1e-12 * scale) {
            throw HubException.unprocessable("affine transformation is not invertible");
        }
        return new double[]{
                (bx * e - b * by) / det,
                (a * by - bx * d) / det
        };
    }

    /** 用已知真值计算残差（米）；供求解器内部与单测使用。 */
    public double residualMeters(double lon, double lat, double lx, double ly) {
        double[] p = localToWgs84(lx, ly);
        double dx = (p[0] - lon) * METERS_PER_DEGREE * lonScale;
        double dy = (p[1] - lat) * METERS_PER_DEGREE;
        return Math.hypot(dx, dy);
    }
}
