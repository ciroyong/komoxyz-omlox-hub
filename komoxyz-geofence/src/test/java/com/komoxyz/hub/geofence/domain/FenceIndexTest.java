package com.komoxyz.hub.geofence.domain;

import com.komoxyz.hub.common.model.entity.Fence;
import com.komoxyz.hub.common.model.geo.FenceRegion;
import com.komoxyz.hub.common.model.geo.Point;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * STRtree 索引的分桶与粗筛。
 *
 * <p>这里验证的是"能不能找到"：索引漏掉一个围栏，就等于那条围栏的 ENTER/EXIT
 * 彻底消失，而且没有任何报错。所以分桶（frame + floor）与容差外扩都有专门用例。
 */
class FenceIndexTest {

    private static final UUID ZONE_A = UUID.fromString("aaaaaaaa-1111-1111-1111-111111111111");
    private static final UUID ZONE_B = UUID.fromString("bbbbbbbb-1111-1111-1111-111111111111");

    private final FenceIndex index = new FenceIndex();

    @Test
    @DisplayName("本地围栏：同 zone 能查到，换 zone 查不到")
    void localFencesAreBucketedByZone() {
        Fence fence = circle(Point.of(0, 0), 10, null, "local", ZONE_A, null);
        index.rebuild(List.of(fence));

        List<Fence> hit = index.candidates(FenceIndex.frameKeyOf(ZONE_A.toString(), "local"), null, 5, 5, 5);
        List<Fence> otherZone = index.candidates(FenceIndex.frameKeyOf(ZONE_B.toString(), "local"), null, 5, 5, 5);

        assertEquals(List.of(fence), hit);
        assertTrue(otherZone.isEmpty());
    }

    @Test
    @DisplayName("外扩 margin：5m 外扩能把刚好在包围盒外的点纳入粗筛")
    void marginExpandsSearch() {
        Fence fence = circle(Point.of(0, 0), 10, null, "local", ZONE_A, null);
        index.rebuild(List.of(fence));
        String frame = FenceIndex.frameKeyOf(ZONE_A.toString(), "local");

        assertTrue(index.candidates(frame, null, 12, 0, 0).isEmpty(), "margin=0 时包围盒到 x=10 为止");
        assertEquals(1, index.candidates(frame, null, 12, 0, 5).size());
    }

    @Test
    @DisplayName("楼层分桶：不同楼层不互相污染，不带楼层时查全部桶")
    void floorBuckets() {
        Fence secondFloor = circle(Point.of(0, 0), 10, 2, "local", ZONE_A, null);
        index.rebuild(List.of(secondFloor));
        String frame = FenceIndex.frameKeyOf(ZONE_A.toString(), "local");

        assertTrue(index.candidates(frame, 1, 0, 0, 5).isEmpty());
        assertEquals(1, index.candidates(frame, 2, 0, 0, 5).size());
        assertEquals(1, index.candidates(frame, null, 0, 0, 5).size());
    }

    @Test
    @DisplayName("无楼层围栏对所有楼层可见")
    void anyFloorFence() {
        Fence noFloor = circle(Point.of(0, 0), 10, null, "local", ZONE_A, null);
        index.rebuild(List.of(noFloor));

        assertEquals(1, index.candidates(FenceIndex.frameKeyOf(ZONE_A.toString(), "local"), 7, 0, 0, 5).size());
    }

    @Test
    @DisplayName("local 围栏没有 zone_id：不建桶（entity 已拦截，这里再挡一次）")
    void localFenceWithoutZoneIsSkipped() {
        index.rebuild(List.of(circle(Point.of(0, 0), 10, null, "local", null, null)));

        assertEquals(0, index.size());
        assertTrue(index.isEmpty());
    }

    @Test
    @DisplayName("rebuild 是全量替换：旧围栏连同它的状态一起消失")
    void rebuildReplacesPreviousContent() {
        Fence old = circle(Point.of(0, 0), 10, null, "local", ZONE_A, null);
        Fence fresh = circle(Point.of(50, 50), 10, null, "local", ZONE_A, null);

        index.rebuild(List.of(old));
        index.rebuild(List.of(fresh));

        assertEquals(1, index.size());
        assertTrue(index.find(old.id()).isEmpty());
        assertEquals(fresh, index.find(fresh.id()).orElseThrow());
    }

    @Test
    @DisplayName("EPSG:4326 圆形围栏：radius 按米换算，不会建成 ±radius 度的巨盒")
    void wgs84CircleRadiusIsMeters() {
        // 北纬 50°，半径 10m：约 1.4e-4°（经度）/ 9e-5°（纬度）
        Fence fence = circle(Point.of(8.0, 50.0), 10, null, "EPSG:4326", null, null);
        index.rebuild(List.of(fence));
        String frame = FenceIndex.frameKeyOf(null, "EPSG:4326");

        assertEquals(1, index.candidates(frame, null, 8.0, 50.00005, 0).size(), "5m 内应命中");
        assertTrue(index.candidates(frame, null, 8.0, 50.01, 0).isEmpty(),
                "1.1km 外不应命中（命中说明半径被当成度用了）");
    }

    @Test
    @DisplayName("frameKeyOf：local 要带 zone，4326 统一成 crs:EPSG:4326")
    void frameKeys() {
        assertEquals("local:" + ZONE_A, FenceIndex.frameKeyOf(ZONE_A.toString(), "local"));
        assertEquals("crs:EPSG:4326", FenceIndex.frameKeyOf(null, "EPSG:4326"));
        assertEquals("crs:EPSG:32632", FenceIndex.frameKeyOf(null, "epsg:32632"));
        assertTrue(index.isEmpty());
    }

    @Test
    @DisplayName("围栏自身的 exit_tolerance 也计入包围盒")
    void fenceToleranceIsPaddedIntoEnvelope() {
        // 半径 10m 的圆 + 容差 8m：x=16 仍应被粗筛拿到（否则容差判定永远走不到）
        Fence fence = circle(Point.of(0, 0), 10, null, "local", ZONE_A, 8.0);
        index.rebuild(List.of(fence));

        assertEquals(1, index.candidates(FenceIndex.frameKeyOf(ZONE_A.toString(), "local"), null, 16, 0, 0).size());
        assertFalse(index.isEmpty());
    }

    private static Fence circle(Point center, double radius, Integer floor, String crs, UUID zoneId,
                                Double exitTolerance) {
        return new Fence(UUID.randomUUID(), new FenceRegion.PointRegion(center), radius, null, floor,
                null, "circle", null, exitTolerance, null, null, null, null, null, crs, zoneId, null, null);
    }
}
