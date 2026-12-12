package com.komoxyz.hub.geofence.domain;

import com.komoxyz.hub.common.model.entity.Fence;
import com.komoxyz.hub.common.model.geo.FenceRegion;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.common.model.geo.Polygon;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 三维判定的语义测试。
 *
 * <p>重点：点在边上算内、洞算外、{@code extrusion=0} 是平面切片，
 * 以及<b>经纬度围栏的距离也要换算成米</b>（否则和米制容差比会差 5 个数量级）。
 */
class GeometryJudgeTest {

    private static final UUID ZONE = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Test
    @DisplayName("多边形：内部为负、外部为正，距离是到最近边的距离")
    void polygonSignedDistance() {
        Fence fence = polygonFence(square(0, 0, 10, 10), "local", null);

        assertEquals(-5.0, GeometryJudge.signedDistanceMeters(fence, 5, 5), 1e-9);
        assertEquals(2.0, GeometryJudge.signedDistanceMeters(fence, 12, 5), 1e-9);
    }

    @Test
    @DisplayName("点在边上：有符号距离为 0（按内部处理）")
    void pointOnEdgeIsZero() {
        Fence fence = polygonFence(square(0, 0, 10, 10), "local", null);

        assertEquals(0.0, GeometryJudge.signedDistanceMeters(fence, 10, 5), 1e-9);
        assertEquals(0.0, GeometryJudge.signedDistanceMeters(fence, 0, 0), 1e-9);
    }

    @Test
    @DisplayName("带洞多边形：落在洞里算外部，距离取到内环的距离")
    void polygonWithHole() {
        double[][] outer = new double[][]{{0, 0}, {10, 0}, {10, 10}, {0, 10}, {0, 0}};
        double[][] hole = new double[][]{{4, 4}, {6, 4}, {6, 6}, {4, 6}, {4, 4}};
        Fence fence = polygonFence(new Polygon(Polygon.TYPE, new double[][][]{outer, hole}), "local", null);

        assertTrue(GeometryJudge.signedDistanceMeters(fence, 2, 5) < 0, "外环内且不在洞里 → 内部");
        assertEquals(1.0, GeometryJudge.signedDistanceMeters(fence, 5, 5), 1e-9);
    }

    @Test
    @DisplayName("圆形围栏：dist(center) - radius")
    void circleSignedDistance() {
        Fence fence = circleFence(Point.of(0, 0), 5.0, "local", null);

        assertEquals(-2.0, GeometryJudge.signedDistanceMeters(fence, 3, 0), 1e-9);
        assertEquals(0.0, GeometryJudge.signedDistanceMeters(fence, 5, 0), 1e-9);
        assertEquals(3.0, GeometryJudge.signedDistanceMeters(fence, 8, 0), 1e-9);
    }

    @Test
    @DisplayName("EPSG:4326 多边形：距离按米返回，不是度")
    void wgs84DistanceIsMeters() {
        // 约 0.002° × 0.002° 的方块（北纬 50°：经度 1° ≈ 71.6km，纬度 1° ≈ 111.3km）
        double[][] ring = new double[][]{
                {8.000, 50.000}, {8.002, 50.000}, {8.002, 50.002}, {8.000, 50.002}, {8.000, 50.000}};
        Fence fence = polygonFence(new Polygon(Polygon.TYPE, new double[][][]{ring}), "EPSG:4326", null);

        double distance = GeometryJudge.signedDistanceMeters(fence, 8.001, 50.001);

        // 最近边是经度方向：0.001° × 111320 × cos(50°) ≈ 71.5m
        assertTrue(distance < -70 && distance > -73,
                "距最近边应约 -71.5m，实际 " + distance + "（返回度数说明单位没换算）");
    }

    @Test
    @DisplayName("EPSG:4326 圆形：半径按米比较")
    void wgs84CircleRadiusInMeters() {
        Fence fence = circleFence(Point.of(8.000, 50.000), 10.0, "EPSG:4326", null);

        // 向北 0.0001° ≈ 11.13m，半径 10m → 约 +1.13m
        double distance = GeometryJudge.signedDistanceMeters(fence, 8.000, 50.0001);

        assertTrue(distance > 1.0 && distance < 1.3, "应约 +1.13m，实际 " + distance);
    }

    @Test
    @DisplayName("垂直：extrusion=0 是平面切片，差 1mm 就不命中")
    void extrusionZeroIsSlice() {
        Fence fence = extrudedFence(2, 0.0);

        assertTrue(GeometryJudge.verticallyApplicable(fence, 2, 6.0, 3.0));
        assertFalse(GeometryJudge.verticallyApplicable(fence, 2, 6.001, 3.0));
    }

    @Test
    @DisplayName("垂直：无 floor 无 extrusion → 无限高")
    void noFloorNoExtrusionIsUnbounded() {
        Fence fence = extrudedFence(null, null);

        assertTrue(GeometryJudge.verticallyApplicable(fence, null, null, 3.0));
        assertTrue(GeometryJudge.verticallyApplicable(fence, 99, 1234.5, 3.0));
    }

    @Test
    @DisplayName("垂直：有 floor 无 extrusion → 只判楼层相等")
    void floorOnlyMatchesFloor() {
        Fence fence = extrudedFence(3, null);

        assertTrue(GeometryJudge.verticallyApplicable(fence, 3, null, 3.0));
        assertFalse(GeometryJudge.verticallyApplicable(fence, 2, null, 3.0));
    }

    @Test
    @DisplayName("垂直：floor + extrusion → z ∈ [base, base + extrusion]")
    void floorWithExtrusion() {
        Fence fence = extrudedFence(1, 3.0);

        assertTrue(GeometryJudge.verticallyApplicable(fence, 1, 4.0, 3.0));
        assertFalse(GeometryJudge.verticallyApplicable(fence, 1, 7.0, 3.0));
    }

    @Test
    @DisplayName("垂直：位置只有 z 没有 floor 时也按 base 判定")
    void zWithoutFloor() {
        Fence fence = extrudedFence(2, 3.0);

        assertTrue(GeometryJudge.verticallyApplicable(fence, null, 6.5, 3.0));
        assertFalse(GeometryJudge.verticallyApplicable(fence, null, 9.5, 3.0));
    }

    private static double[][] localSquare(double minX, double minY, double maxX, double maxY) {
        return new double[][]{
                {minX, minY}, {maxX, minY}, {maxX, maxY}, {minX, maxY}, {minX, minY}};
    }

    private static Polygon square(double minX, double minY, double maxX, double maxY) {
        return new Polygon(Polygon.TYPE, new double[][][]{localSquare(minX, minY, maxX, maxY)});
    }

    private static Fence polygonFence(Polygon polygon, String crs, UUID zoneId) {
        return fence(new FenceRegion.PolygonRegion(polygon), null, null, crs, zoneId);
    }

    private static Fence circleFence(Point center, double radius, String crs, UUID zoneId) {
        return fence(new FenceRegion.PointRegion(center), radius, null, crs, zoneId);
    }

    private static Fence extrudedFence(Integer floor, Double extrusion) {
        return new Fence(UUID.randomUUID(), new FenceRegion.PointRegion(Point.of(0, 0)), 5.0,
                extrusion, floor, null, "extruded", null, null, null, null, null, null, null,
                "local", ZONE, null, null);
    }

    private static Fence fence(FenceRegion region, Double radius, Integer floor, String crs, UUID zoneId) {
        return new Fence(UUID.randomUUID(), region, radius, null, floor, null, "test",
                null, null, null, null, null, null, null, crs, zoneId, null, null);
    }
}
