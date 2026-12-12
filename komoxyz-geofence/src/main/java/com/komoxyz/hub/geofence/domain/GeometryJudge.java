package com.komoxyz.hub.geofence.domain;

import com.komoxyz.hub.common.model.entity.Fence;
import com.komoxyz.hub.common.model.geo.FenceRegion;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.common.model.geo.Polygon;

/**
 * 三维点-in-围栏判定：水平用几何，垂直用 floor/extrusion。
 *
 * <p>状态机只吃一个<b>有符号距离</b>（内部为负、外部为正、米），
 * 所有几何差异（多边形 / 圆）都在这里消化掉。
 *
 * <p>三条容易踩空的规则：
 * <ul>
 *   <li><b>点在边上算内部</b>：射线法对边界点的结果依赖射线方向，不显式处理会出现
 *       "同一点相邻两次上报判定翻转"，直接制造伪 ENTER/EXIT。</li>
 *   <li>多边形支持<b>洞</b>（内环）：外环内但落在洞里 = 外部。</li>
 *   <li>{@code extrusion == 0} 是<b>平面切片</b>（{@code |z - floorBase| < 1mm}），
 *       不是"无限薄"的近似 —— 差 1cm 就不命中，这正是规范想要的语义。</li>
 * </ul>
 *
 * <p><b>本类是纯几何</b>：不做坐标变换。传进来的 x/y 必须已经与围栏在同一个坐标系
 * （local 围栏收 local 坐标，wgs84 围栏收经纬度）—— 变换是 ingest 的职责。
 */
public final class GeometryJudge {

    /** 1mm：浮点比较的容差，同时也是 extrusion=0 切片的厚度阈值。 */
    private static final double EPSILON_METERS = 1e-3;

    /**
     * 经纬度坐标下的"1mm"：1e-8 度 ≈ 1.1mm。
     *
     * <p>这个常量不能与上面的米制容差混用：在 4326 围栏上用 1e-3 度做边界容差，
     * 等于把"在边上"的判断拓宽到 100 米，整片区域都会被当成边界。
     */
    private static final double EPSILON_DEGREES = 1e-8;

    /** 1 度 ≈ 111.32km：经纬度围栏的距离必须换算成米，否则和「米制容差」比较会差 5 个数量级。 */
    private static final double METERS_PER_DEGREE = 111_320d;

    private GeometryJudge() {
    }

    /**
     * 有符号距离（米，内部为负）。
     *
     * <p><b>返回的必须是米</b>，因为状态机拿它和 {@code exit_tolerance}/{@code entry_tolerance}
     * 比（那两者是米）。{@code EPSG:4326} 围栏的几何是度，这里按查询点自身纬度做
     * 局部线性缩放（{@code 1° ≈ 111.32km}，经度乘 {@code cos(lat)}）—— 误差在千米尺度 &lt; 0.1%，
     * 对几米级的容差判定完全够用；而且这是<b>标量换算，不是坐标变换</b>，变换仍是 ingest 的职责。
     *
     * <p>其它 CRS（如 {@code EPSG:32632}）：单位未知，原样返回。调用方
     * （{@code GeofenceService}）根本不会把这些桶的点送进来，所以这里只是防御。
     *
     * @param x 围栏坐标系下的 x（经度或 local x）
     * @param y 围栏坐标系下的 y（纬度或 local y）
     */
    public static double signedDistanceMeters(Fence fence, double x, double y) {
        FenceRegion region = fence.region();
        boolean local = isLocal(fence);
        // 经度方向的米长度随纬度收缩，纬度方向近似常数
        double scaleX = local ? 1d : METERS_PER_DEGREE * Math.cos(Math.toRadians(y));
        double scaleY = local ? 1d : METERS_PER_DEGREE;
        if (region instanceof FenceRegion.PointRegion pointRegion) {
            Point center = pointRegion.point();
            double radius = fence.radius() == null ? 0d : fence.radius();
            double distance = Math.hypot((x - center.x()) * scaleX, (y - center.y()) * scaleY);
            return distance - radius;
        }
        if (region instanceof FenceRegion.PolygonRegion polygonRegion) {
            return polygonSignedDistance(polygonRegion.polygon(), x, y, epsilonOf(fence), scaleX, scaleY);
        }
        throw new IllegalArgumentException("unsupported fence region: " + region);
    }

    /**
     * 垂直维度是否"可能命中"。
     *
     * <p>返回 {@code false} 表示这条位置与围栏不在同一楼层/高度区间，<b>应整体跳过</b>：
     * 既不算进入也不算离开。楼层切换导致的离开由 {@code timeout} 兜底（derived_from=TIMEOUT），
     * 这是规范语义 —— 不能凭空发一个 EXIT。
     *
     * @param locationFloor 上报里的 floor，可为 null
     * @param z             上报里的第三维（米），二维位置为 null
     * @param floorHeightMeters 楼层高（米）
     */
    public static boolean verticallyApplicable(Fence fence, Integer locationFloor, Double z,
                                               double floorHeightMeters) {
        Integer fenceFloor = fence.floor();
        if (fenceFloor == null) {
            // 无楼层信息：extrusion 在没有 base 时无从夹取，退化成"只看水平"
            return true;
        }
        double base = fenceFloor * floorHeightMeters;
        Double effectiveZ = z;
        if (effectiveZ == null && locationFloor != null) {
            effectiveZ = locationFloor * floorHeightMeters;
        }
        Double extrusion = fence.extrusion();
        if (extrusion == null) {
            // 无 extrusion + 有 floor：只判楼层相等
            if (locationFloor != null) {
                return locationFloor.equals(fenceFloor);
            }
            // 没带楼层也没带 z：无从判断，按"可能在该层"放行（宁可多判，不可漏判）
            return effectiveZ == null || (effectiveZ >= base - EPSILON_METERS
                    && effectiveZ < base + floorHeightMeters);
        }
        if (effectiveZ == null) {
            // 有 extrusion 但位置是纯二维且没有 floor：无法验证高度，放行
            return true;
        }
        if (extrusion == 0d) {
            return Math.abs(effectiveZ - base) < EPSILON_METERS;
        }
        return effectiveZ >= base - EPSILON_METERS && effectiveZ <= base + extrusion + EPSILON_METERS;
    }

    private static double polygonSignedDistance(Polygon polygon, double x, double y, double epsilon,
                                                double scaleX, double scaleY) {
        double[][][] rings = polygon.coordinates();
        boolean inside = ringContains(rings[0], x, y, epsilon);
        if (inside) {
            for (int i = 1; i < rings.length; i++) {
                if (ringContains(rings[i], x, y, epsilon)) {
                    inside = false;
                    break;
                }
            }
        }
        double nearest = Double.MAX_VALUE;
        for (double[][] ring : rings) {
            nearest = Math.min(nearest, ringDistance(ring, x, y, scaleX, scaleY));
        }
        return inside ? -nearest : nearest;
    }

    /** 射线法；先判"点是否在边上"，在边上直接算内部。 */
    private static boolean ringContains(double[][] ring, double x, double y, double epsilon) {
        boolean inside = false;
        for (int i = 0, j = ring.length - 1; i < ring.length; j = i++) {
            double xi = ring[i][0];
            double yi = ring[i][1];
            double xj = ring[j][0];
            double yj = ring[j][1];
            if (pointOnSegment(x, y, xi, yi, xj, yj, epsilon)) {
                return true;
            }
            boolean crosses = ((yi > y) != (yj > y))
                    && (x < (xj - xi) * (y - yi) / (yj - yi) + xi);
            if (crosses) {
                inside = !inside;
            }
        }
        return inside;
    }

    private static boolean pointOnSegment(double px, double py, double ax, double ay, double bx, double by,
                                          double epsilon) {
        double cross = (bx - ax) * (py - ay) - (by - ay) * (px - ax);
        double length = Math.hypot(bx - ax, by - ay);
        if (length == 0d) {
            return Math.hypot(px - ax, py - ay) < epsilon;
        }
        // 到直线距离超过容差就不在边上
        if (Math.abs(cross) / length > epsilon) {
            return false;
        }
        // 还必须落在线段范围内（含端点）
        return px >= Math.min(ax, bx) - epsilon && px <= Math.max(ax, bx) + epsilon
                && py >= Math.min(ay, by) - epsilon && py <= Math.max(ay, by) + epsilon;
    }

    private static double epsilonOf(Fence fence) {
        return isLocal(fence) ? EPSILON_METERS : EPSILON_DEGREES;
    }

    /** local 围栏的坐标就是米；其余（4326 等）是度。 */
    private static boolean isLocal(Fence fence) {
        return "local".equalsIgnoreCase(fence.effectiveCrs());
    }

    /**
     * 到最近边的距离，单位米。
     *
     * <p>做法是把顶点相对查询点做各向异性缩放（经度乘 {@code cos(lat)}），
     * 于是「查询点」就是原点，直接算原点到线段的距离即可 —— 缩放是线性的，
     * 线段仍是线段，拓扑（内部/外部）不受影响，所以符号判定仍在原始坐标里做。
     */
    private static double ringDistance(double[][] ring, double x, double y, double scaleX, double scaleY) {
        double best = Double.MAX_VALUE;
        for (int i = 0, j = ring.length - 1; i < ring.length; j = i++) {
            best = Math.min(best, segmentDistance(0d, 0d,
                    (ring[j][0] - x) * scaleX, (ring[j][1] - y) * scaleY,
                    (ring[i][0] - x) * scaleX, (ring[i][1] - y) * scaleY));
        }
        return best;
    }

    private static double segmentDistance(double px, double py, double ax, double ay, double bx, double by) {
        double dx = bx - ax;
        double dy = by - ay;
        double lengthSquared = dx * dx + dy * dy;
        if (lengthSquared == 0d) {
            return Math.hypot(px - ax, py - ay);
        }
        double t = ((px - ax) * dx + (py - ay) * dy) / lengthSquared;
        t = Math.max(0d, Math.min(1d, t));
        return Math.hypot(px - (ax + t * dx), py - (ay + t * dy));
    }
}
