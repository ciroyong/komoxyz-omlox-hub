package com.komoxyz.hub.geofence.domain;

import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.index.strtree.STRtree;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 两两碰撞的几何部分：两个圆（{@code center + radius}）是否相交。
 *
 * <p>规范里 trackable 的碰撞体可以是 {@code geometry} 或 {@code radius}。
 * hub 只用 {@code radius}：位置只是一个点，没有朝向，拿多边形本体算相交需要
 * 姿态参数（规范也没给）。半径是规范明确支持、且与"点 + 朝向未知"自洽的模型。
 *
 * <p>候选对用 STRtree 查近邻，避免 O(n²)。配对结果<b>强制</b>
 * {@code first < second}（UUID 字符串比较）：PG 的 {@code ck_collision_pair}
 * 约束要求这个顺序，应用层不先排好，落库会直接失败。
 *
 * <p>迟滞：分离必须超过 {@code exit_tolerance}（由调用方并入 {@code hysteresisMeters}）
 * 才算结束 —— 否则贴在一起时 start/end 会高速翻转。
 */
public final class CollisionDetector {

    private static final double EARTH_RADIUS_METERS = 6_371_000d;

    private CollisionDetector() {
    }

    /**
     * 一个碰撞体。
     *
     * @param floor 楼层，可为 null；两边都有楼层且不同则不算碰撞
     */
    public record Footprint(UUID trackableId, double xMeters, double yMeters, double radiusMeters, Integer floor) {
    }

    /** 有序对：{@code first} 的 UUID 字符串小于 {@code second}。 */
    public record Pair(UUID first, UUID second) {
    }

    public static List<Pair> overlappingPairs(Collection<Footprint> footprints, double hysteresisMeters) {
        if (footprints == null || footprints.size() < 2) {
            return List.of();
        }
        double maxRadius = 0d;
        for (Footprint footprint : footprints) {
            maxRadius = Math.max(maxRadius, Math.max(footprint.radiusMeters(), 0d));
        }
        double hysteresis = Math.max(hysteresisMeters, 0d);

        STRtree tree = new STRtree();
        for (Footprint footprint : footprints) {
            tree.insert(new Envelope(footprint.xMeters(), footprint.xMeters(),
                    footprint.yMeters(), footprint.yMeters()), footprint);
        }
        tree.build();

        // 两圆心距离 <= rA + rB + hysteresis 才算相交；查询半径因此要覆盖 2*maxRadius
        double reach = 2 * maxRadius + hysteresis;
        Set<Pair> pairs = new LinkedHashSet<>();
        for (Footprint footprint : footprints) {
            Envelope query = new Envelope(
                    footprint.xMeters() - reach, footprint.xMeters() + reach,
                    footprint.yMeters() - reach, footprint.yMeters() + reach);
            for (Object hit : tree.query(query)) {
                Footprint other = (Footprint) hit;
                if (other.trackableId().equals(footprint.trackableId()) || !sameFloor(footprint, other)) {
                    continue;
                }
                double threshold = Math.max(footprint.radiusMeters(), 0d)
                        + Math.max(other.radiusMeters(), 0d) + hysteresis;
                if (centerDistance(footprint, other) <= threshold) {
                    pairs.add(ordered(footprint.trackableId(), other.trackableId()));
                }
            }
        }
        return new ArrayList<>(pairs);
    }

    /** 两点间距离（米）。输入是已经换算过的米制平面坐标。 */
    public static double centerDistance(Footprint a, Footprint b) {
        return Math.hypot(a.xMeters() - b.xMeters(), a.yMeters() - b.yMeters());
    }

    /**
     * 经纬度 → 米制平面（等距圆柱投影，以该点自身纬度作基准）。
     *
     * <p>碰撞只关心几十米内的相对距离，这个近似在千米尺度内误差 &lt; 0.1%，
     * 比引入一次 proj4j 变换便宜得多。坐标<b>不再</b>用于对外输出（事件里用原始经纬度）。
     */
    public static double[] toMeters(double longitude, double latitude) {
        double x = Math.toRadians(longitude) * EARTH_RADIUS_METERS * Math.cos(Math.toRadians(latitude));
        double y = Math.toRadians(latitude) * EARTH_RADIUS_METERS;
        return new double[]{x, y};
    }

    private static boolean sameFloor(Footprint a, Footprint b) {
        return a.floor() == null || b.floor() == null || a.floor().equals(b.floor());
    }

    private static Pair ordered(UUID a, UUID b) {
        return a.toString().compareTo(b.toString()) <= 0 ? new Pair(a, b) : new Pair(b, a);
    }
}
