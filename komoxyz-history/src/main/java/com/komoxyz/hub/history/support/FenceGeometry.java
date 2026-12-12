package com.komoxyz.hub.history.support;

/**
 * 围栏形状在 PostGIS 查询里的两种表达。
 *
 * <p>omlox 的 {@code Fence.region} 是 {@code oneOf(Point, Polygon)}：
 * <ul>
 *   <li><b>Polygon</b> → {@code ST_Contains(多边形, 点)}</li>
 *   <li><b>Point + radius</b> → 圆，用 {@code ST_DWithin(geography, geography, 米)}
 *       而不是在内存里算距离 —— 球面距离交给 PostGIS，避免自己写 Haversine
 *       再和围栏判定用的公式对不上</li>
 * </ul>
 *
 * <p>两个形状都已换算到 WGS84（{@code geom} 恒为 4326），原始 CRS 只影响输入。
 */
public sealed interface FenceGeometry {

    /**
     * 多边形围栏。
     *
     * @param wkt {@code POLYGON((...))}，已转到 WGS84；直接传给 {@code ST_GeomFromText(?, 4326)}
     */
    record PolygonShape(String wkt) implements FenceGeometry {
    }

    /**
     * 圆形围栏（Point region + radius）。
     *
     * @param radius 米
     */
    record CircleShape(double lon, double lat, double radius) implements FenceGeometry {
    }
}
