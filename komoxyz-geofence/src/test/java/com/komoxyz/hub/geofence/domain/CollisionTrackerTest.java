package com.komoxyz.hub.geofence.domain;

import com.komoxyz.hub.common.enums.CollisionEventType;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 碰撞三阶段：{@code collision_start → colliding* → collision_end}。
 *
 * <p>{@code colliding} 是心跳，不能当"又一次开始"；{@code collision_end} 必须带
 * 最初那个 {@code start_time}，否则下游算不出碰撞持续时长。
 */
class CollisionTrackerTest {

    private static final UUID A = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");
    private static final UUID B = UUID.fromString("bbbbbbbb-0000-0000-0000-000000000002");
    private static final Instant T0 = Instant.parse("2026-12-11T10:00:00Z");

    private final CollisionTracker tracker = new CollisionTracker();

    @Test
    @DisplayName("完整生命周期：START → COLLIDING → END，start_time 全程一致")
    void fullLifecycle() {
        assertTrue(tracker.onPosition(subject(A, 0, 0), T0, 0, 1000).isEmpty(), "只有一个主体时不会碰撞");

        List<CollisionTracker.CollisionSignal> start = tracker.onPosition(subject(B, 1.5, 0), T0, 0, 1000);
        assertEquals(1, start.size());
        assertEquals(CollisionEventType.COLLISION_START, start.get(0).type());
        assertEquals(A, start.get(0).pair().first());
        assertEquals(T0, start.get(0).startTime());
        assertNull(start.get(0).endTime());

        assertTrue(tracker.onPosition(subject(B, 1.5, 0), T0.plusMillis(500), 0, 1000).isEmpty(),
                "间隔未到不重发 colliding");

        List<CollisionTracker.CollisionSignal> colliding =
                tracker.onPosition(subject(B, 1.6, 0), T0.plusMillis(1100), 0, 1000);
        assertEquals(1, colliding.size());
        assertEquals(CollisionEventType.COLLIDING, colliding.get(0).type());
        assertEquals(T0, colliding.get(0).startTime(), "心跳仍带最初的开始时刻");

        List<CollisionTracker.CollisionSignal> end =
                tracker.onPosition(subject(B, 20, 0), T0.plus(Duration.ofSeconds(2)), 0, 1000);
        assertEquals(1, end.size());
        assertEquals(CollisionEventType.COLLISION_END, end.get(0).type());
        assertEquals(T0, end.get(0).startTime());
        assertEquals(T0.plus(Duration.ofSeconds(2)), end.get(0).endTime());
        assertTrue(tracker.snapshot().isEmpty());
    }

    @Test
    @DisplayName("迟滞：分离后仍挨着不算 END，真正离开才 END")
    void hysteresisKeepsPairAlive() {
        tracker.onPosition(subject(A, 0, 0), T0, 1.0, 0);
        tracker.onPosition(subject(B, 1.5, 0), T0, 1.0, 0);

        // 距离 2.5m：半径和 2m 之外，但在 +1m 迟滞之内
        assertTrue(tracker.onPosition(subject(B, 2.5, 0), T0.plusMillis(100), 1.0, 0).isEmpty());
        assertEquals(1, tracker.snapshot().size());

        List<CollisionTracker.CollisionSignal> end =
                tracker.onPosition(subject(B, 4, 0), T0.plusMillis(200), 1.0, 0);
        assertEquals(1, end.size());
        assertEquals(CollisionEventType.COLLISION_END, end.get(0).type());
    }

    @Test
    @DisplayName("colliding 间隔 <= 0：只在开始/结束时发")
    void noHeartbeatWhenIntervalDisabled() {
        tracker.onPosition(subject(A, 0, 0), T0, 0, 0);
        assertEquals(1, tracker.onPosition(subject(B, 0.5, 0), T0, 0, 0).size());

        assertTrue(tracker.onPosition(subject(B, 0.6, 0), T0.plus(Duration.ofSeconds(10)), 0, 0).isEmpty());
    }

    @Test
    @DisplayName("forget：主体被删/关闭碰撞后不再参与，也不产生 END")
    void forgetRemovesSubject() {
        tracker.onPosition(subject(A, 0, 0), T0, 0, 1000);
        tracker.onPosition(subject(B, 0.5, 0), T0, 0, 1000);

        tracker.forget(A);

        assertTrue(tracker.snapshot().isEmpty());
        assertTrue(tracker.onPosition(subject(B, 0.5, 0), T0.plusMillis(100), 0, 1000).isEmpty());
    }

    private static CollisionTracker.Subject subject(UUID id, double x, double y) {
        // 米制坐标只用于几何；经纬度留 0 不影响本测试
        return new CollisionTracker.Subject(id, x, y, 1.0, null, 0, 0);
    }
}
