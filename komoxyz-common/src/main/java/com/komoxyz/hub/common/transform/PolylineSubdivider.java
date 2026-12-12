package com.komoxyz.hub.common.transform;

import com.komoxyz.hub.common.crs.CrsException;

import java.util.ArrayList;
import java.util.List;

/**
 * 按最大边长给折线/多边形环插入中间顶点（{@code fromlocal} 的 {@code subdivide}）。
 *
 * <p>为什么需要：{@code global_reference} 只是单点锚定的切平面近似，
 * 一条 200 m 的边如果只保留两个端点，中间会按直线（而不是大圆弧/真实地形）落点，
 * 围栏判定在边缘会出现米级偏差。细分到 10 m 后误差被摊平到可忽略的量级。
 *
 * <p>输入输出都在<b>局部坐标</b>（单位米），插值用线性内插；第三维存在时一起插值，
 * 两个端点维度不同则按二维处理（GeoJSON 同一 geometry 内维度本应一致）。
 */
public final class PolylineSubdivider {

    private PolylineSubdivider() {
    }

    /**
     * @param vertices           顶点序列；闭合环的最后一点与第一点相同
     * @param maxSegmentMeters   单段最大长度（米），必须 &gt; 0
     * @return 细分后的新数组；不需要细分时原样返回同一个引用
     */
    public static double[][] subdivide(double[][] vertices, double maxSegmentMeters) {
        if (!(maxSegmentMeters > 0)) {
            throw CrsException.unprocessable("max segment length must be positive, got: " + maxSegmentMeters);
        }
        if (vertices == null || vertices.length < 2) {
            return vertices == null ? new double[0][] : vertices;
        }

        List<double[]> out = new ArrayList<>(vertices.length * 2);
        out.add(vertices[0]);
        boolean inserted = false;
        for (int i = 1; i < vertices.length; i++) {
            double[] previous = vertices[i - 1];
            double[] current = vertices[i];
            double length = distance(previous, current);
            // 重复顶点（长度为 0）ceil(0) = 0，不插点，直接保留，不会除零
            int segments = (int) Math.ceil(length / maxSegmentMeters);
            for (int s = 1; s < segments; s++) {
                out.add(interpolate(previous, current, (double) s / segments));
                inserted = true;
            }
            out.add(current);
        }
        return inserted ? out.toArray(double[][]::new) : vertices;
    }

    private static double distance(double[] a, double[] b) {
        return Math.hypot(a[0] - b[0], a[1] - b[1]);
    }

    private static double[] interpolate(double[] a, double[] b, double t) {
        boolean threeDimensional = a.length >= 3 && b.length >= 3;
        double[] point = threeDimensional ? new double[3] : new double[2];
        point[0] = a[0] + (b[0] - a[0]) * t;
        point[1] = a[1] + (b[1] - a[1]) * t;
        if (threeDimensional) {
            point[2] = a[2] + (b[2] - a[2]) * t;
        }
        return point;
    }
}
