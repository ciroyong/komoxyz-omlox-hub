package com.komoxyz.hub.geofence.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 两两相交的几何部分。
 *
 * <p>{@code first < second} 不是风格问题：PG 的 {@code ck_collision_pair} 约束
 * 要求这个顺序，应用层不先排好，落库会直接失败。
 */
class CollisionDetectorTest {

    private static final UUID A = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");
    private static final UUID B = UUID.fromString("bbbbbbbb-0000-0000-0000-000000000002");

    @Test
    @DisplayName("传入 (B, A) 也必须产出 a<b 的有序对")
    void pairIsOrderedRegardlessOfInputOrder() {
        List<CollisionDetector.Pair> pairs = CollisionDetector.overlappingPairs(List.of(
                footprint(B, 0, 0, 1, null),
                footprint(A, 0.5, 0, 1, null)), 0);

        assertEquals(1, pairs.size());
        assertEquals(A, pairs.get(0).first());
        assertEquals(B, pairs.get(0).second());
    }

    @Test
    @DisplayName("圆心距超过半径和：不相交")
    void separatedCirclesDoNotCollide() {
        List<CollisionDetector.Pair> pairs = CollisionDetector.overlappingPairs(List.of(
                footprint(A, 0, 0, 1, null),
                footprint(B, 3, 0, 1, null)), 0);

        assertTrue(pairs.isEmpty());
    }

    @Test
    @DisplayName("迟滞：半径和之外、加上 exit_tolerance 之内仍算相交")
    void hysteresisExtendsThreshold() {
        List<CollisionDetector.Footprint> footprints = List.of(
                footprint(A, 0, 0, 1, null),
                footprint(B, 2.5, 0, 1, null));

        assertTrue(CollisionDetector.overlappingPairs(footprints, 0).isEmpty());
        assertEquals(1, CollisionDetector.overlappingPairs(footprints, 1.0).size());
    }

    @Test
    @DisplayName("楼层不同不算碰撞；一方没楼层则放行")
    void floorMismatchExcludesPair() {
        assertTrue(CollisionDetector.overlappingPairs(List.of(
                footprint(A, 0, 0, 1, 1),
                footprint(B, 0.5, 0, 1, 2)), 0).isEmpty());

        assertEquals(1, CollisionDetector.overlappingPairs(List.of(
                footprint(A, 0, 0, 1, 1),
                footprint(B, 0.5, 0, 1, null)), 0).size());
    }

    @Test
    @DisplayName("经纬度 → 米：纬度 0.0001° ≈ 11.13m")
    void toMeters() {
        double[] origin = CollisionDetector.toMeters(0, 0);
        double[] north = CollisionDetector.toMeters(0, 0.0001);

        assertEquals(0, origin[0], 1e-9);
        assertEquals(0, origin[1], 1e-9);
        assertEquals(0, north[0], 1e-9);
        assertEquals(11.13, north[1], 0.05);
    }

    private static CollisionDetector.Footprint footprint(UUID id, double x, double y, double radius, Integer floor) {
        return new CollisionDetector.Footprint(id, x, y, radius, floor);
    }
}
