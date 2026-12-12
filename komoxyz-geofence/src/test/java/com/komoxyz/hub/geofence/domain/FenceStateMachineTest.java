package com.komoxyz.hub.geofence.domain;

import com.komoxyz.hub.common.enums.FenceEventType;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 4 态转移表逐行测试（不启 Spring、不连 Redis、不读时钟）。
 *
 * <p>约定：{@code d} 为有符号距离，<b>内部为负、外部为正</b>、单位米。
 *
 * <p>这些用例存在的意义不是"跑一遍代码"，而是把任务卡 §4.2 的每一行钉死：
 * 一旦有人改了某个分支，"抖动只产生一个 ENTER"这类不变量会立刻变红。
 */
class FenceStateMachineTest {

    private static final Instant NOW = Instant.parse("2026-12-11T10:00:00Z");

    /** 什么容差都没配：timeout=-1、其余 0。 */
    private static ResolvedTolerances bare() {
        return new ResolvedTolerances(ResolvedTolerances.NO_TIMEOUT, 0, 0, 0, 0, 0, 0);
    }

    @Nested
    @DisplayName("OUTSIDE 的转移")
    class FromOutside {

        @Test
        @DisplayName("d > 0：保持 OUTSIDE，不发事件")
        void staysOutsideWhenFarAway() {
            FenceTransition transition = FenceStateMachine.accept(FenceState.OUTSIDE, 5.0, bare());

            assertEquals(FenceState.OUTSIDE, transition.next());
            assertFalse(transition.hasEvent());
        }

        @Test
        @DisplayName("d <= 0 且无延迟：直接 INSIDE + region_entry")
        void entersImmediately() {
            FenceTransition transition = FenceStateMachine.accept(FenceState.OUTSIDE, -2.0, bare());

            assertEquals(FenceState.INSIDE, transition.next());
            assertEquals(FenceEventType.REGION_ENTRY, transition.event());
            assertEquals(FenceTransition.DERIVED_FROM_LOCATION, transition.derivedFrom());
        }

        @Test
        @DisplayName("entry_delay > 0：先进 ENTERING_PENDING，窗口到期才发 ENTER")
        void entersAfterEntryDelay() {
            ResolvedTolerances tol = new ResolvedTolerances(ResolvedTolerances.NO_TIMEOUT, 0, 0, 0, 0, 0, 3000);

            FenceTransition transition = FenceStateMachine.accept(FenceState.OUTSIDE, -2.0, tol);

            assertEquals(FenceState.ENTERING_PENDING, transition.next());
            assertFalse(transition.hasEvent());
            assertEquals(NOW.plusMillis(3000), FenceStateMachine.pendingDeadline(transition, -2.0, tol, NOW));
        }

        @Test
        @DisplayName("内侧容差带 + entry_tolerance_timeout：进 PENDING，窗口长度取 entry_tolerance_timeout")
        void entersAfterEntryToleranceTimeout() {
            ResolvedTolerances tol = new ResolvedTolerances(ResolvedTolerances.NO_TIMEOUT,
                    0, 2000, 0, 4000, 0, 9000);

            // d=-1m 落在 entry_tolerance(2m) 带内：用它自己的超时，而不是 entry_delay
            FenceTransition transition = FenceStateMachine.accept(FenceState.OUTSIDE, -1.0, tol);

            assertEquals(FenceState.ENTERING_PENDING, transition.next());
            assertEquals(NOW.plusMillis(4000), FenceStateMachine.pendingDeadline(transition, -1.0, tol, NOW));
        }

        @Test
        @DisplayName("内侧容差带但没配 entry_tolerance_timeout：不算「差一点进入」，直接进")
        void toleranceBandWithoutTimeoutEntersImmediately() {
            ResolvedTolerances tol = new ResolvedTolerances(ResolvedTolerances.NO_TIMEOUT, 0, 2000, 0, 0, 0, 0);

            FenceTransition transition = FenceStateMachine.accept(FenceState.OUTSIDE, -1.0, tol);

            assertEquals(FenceState.INSIDE, transition.next());
            assertEquals(FenceEventType.REGION_ENTRY, transition.event());
        }

        @Test
        @DisplayName("d == 0（点在边上）：算内部")
        void edgeCountsAsInside() {
            FenceTransition transition = FenceStateMachine.accept(FenceState.OUTSIDE, 0d, bare());

            assertEquals(FenceState.INSIDE, transition.next());
            assertEquals(FenceEventType.REGION_ENTRY, transition.event());
        }
    }

    @Nested
    @DisplayName("ENTERING_PENDING 的转移")
    class FromEnteringPending {

        @Test
        @DisplayName("d <= 0：确认进入，INSIDE + region_entry")
        void confirmsEntry() {
            FenceTransition transition = FenceStateMachine.accept(FenceState.ENTERING_PENDING, -0.5, bare());

            assertEquals(FenceState.INSIDE, transition.next());
            assertEquals(FenceEventType.REGION_ENTRY, transition.event());
        }

        @Test
        @DisplayName("d > 0：回 OUTSIDE，不发事件（抖动被吞掉）")
        void cancelsEntrySilently() {
            FenceTransition transition = FenceStateMachine.accept(FenceState.ENTERING_PENDING, 0.5, bare());

            assertEquals(FenceState.OUTSIDE, transition.next());
            assertFalse(transition.hasEvent());
        }
    }

    @Nested
    @DisplayName("INSIDE 的转移")
    class FromInside {

        @Test
        @DisplayName("d <= 0：保持 INSIDE，不发事件")
        void staysInside() {
            FenceTransition transition = FenceStateMachine.accept(FenceState.INSIDE, -3.0, bare());

            assertEquals(FenceState.INSIDE, transition.next());
            assertFalse(transition.hasEvent());
        }

        @Test
        @DisplayName("迟滞区内且没配 tolerance_timeout：保持 INSIDE，不发事件（规范：remain within）")
        void staysInsideHysteresisWithoutToleranceTimeout() {
            ResolvedTolerances tol = new ResolvedTolerances(ResolvedTolerances.NO_TIMEOUT, 3000, 0, 0, 0, 0, 0);

            FenceTransition transition = FenceStateMachine.accept(FenceState.INSIDE, 2.0, tol);

            assertEquals(FenceState.INSIDE, transition.next());
            assertFalse(transition.hasEvent());
            assertNull(FenceStateMachine.pendingDeadline(transition, 2.0, tol, NOW));
        }

        @Test
        @DisplayName("迟滞区内且 tolerance_timeout > 0：EXITING_PENDING，窗口 = tolerance_timeout")
        void delaysExitInsideHysteresis() {
            ResolvedTolerances tol = new ResolvedTolerances(ResolvedTolerances.NO_TIMEOUT, 3000, 0, 2000, 0, 0, 0);

            FenceTransition transition = FenceStateMachine.accept(FenceState.INSIDE, 2.0, tol);

            assertEquals(FenceState.EXITING_PENDING, transition.next());
            assertFalse(transition.hasEvent());
            assertEquals(NOW.plusMillis(2000), FenceStateMachine.pendingDeadline(transition, 2.0, tol, NOW));
        }

        @Test
        @DisplayName("出了迟滞区且没配任何延迟/超时：OUTSIDE + region_exit")
        void exitsBeyondHysteresisImmediately() {
            ResolvedTolerances tol = new ResolvedTolerances(ResolvedTolerances.NO_TIMEOUT, 3000, 0, 0, 0, 0, 0);

            FenceTransition transition = FenceStateMachine.accept(FenceState.INSIDE, 10.0, tol);

            assertEquals(FenceState.OUTSIDE, transition.next());
            assertEquals(FenceEventType.REGION_EXIT, transition.event());
            assertEquals(FenceTransition.DERIVED_FROM_LOCATION, transition.derivedFrom());
        }

        @Test
        @DisplayName("出了迟滞区：EXITING_PENDING，窗口取 exit_delay（不取 max）")
        void delaysExitBeyondHysteresis() {
            ResolvedTolerances tol = new ResolvedTolerances(ResolvedTolerances.NO_TIMEOUT, 3000, 0, 5000, 0, 1000, 0);

            FenceTransition transition = FenceStateMachine.accept(FenceState.INSIDE, 10.0, tol);

            assertEquals(FenceState.EXITING_PENDING, transition.next());
            assertEquals(NOW.plusMillis(1000), FenceStateMachine.pendingDeadline(transition, 10.0, tol, NOW));
        }
    }

    @Nested
    @DisplayName("EXITING_PENDING 的转移")
    class FromExitingPending {

        @Test
        @DisplayName("d <= 0：取消退出，回 INSIDE，不发事件")
        void cancelsExitSilently() {
            FenceTransition transition = FenceStateMachine.accept(FenceState.EXITING_PENDING, -0.1, bare());

            assertEquals(FenceState.INSIDE, transition.next());
            assertFalse(transition.hasEvent());
            assertNull(FenceStateMachine.pendingDeadline(transition, -0.1, bare(), NOW));
        }

        @Test
        @DisplayName("d > 0：保持 EXITING_PENDING，等计时器")
        void keepsWaiting() {
            FenceTransition transition = FenceStateMachine.accept(FenceState.EXITING_PENDING, 8.0, bare());

            assertEquals(FenceState.EXITING_PENDING, transition.next());
            assertFalse(transition.hasEvent());
        }
    }

    @Nested
    @DisplayName("确认窗口到期")
    class PendingDeadline {

        @Test
        @DisplayName("未到期：不产生事件")
        void notYetDue() {
            Optional<FenceTransition> transition = FenceStateMachine.checkPending(
                    FenceState.ENTERING_PENDING, NOW.plusMillis(500), NOW);

            assertTrue(transition.isEmpty());
        }

        @Test
        @DisplayName("ENTERING_PENDING 到期：INSIDE + region_entry")
        void enteringDue() {
            FenceTransition transition = FenceStateMachine.checkPending(
                    FenceState.ENTERING_PENDING, NOW, NOW).orElseThrow();

            assertEquals(FenceState.INSIDE, transition.next());
            assertEquals(FenceEventType.REGION_ENTRY, transition.event());
        }

        @Test
        @DisplayName("EXITING_PENDING 到期：region_exit，derived_from 仍是 LOCATION")
        void exitingDue() {
            FenceTransition transition = FenceStateMachine.checkPending(
                    FenceState.EXITING_PENDING, NOW, NOW).orElseThrow();

            assertEquals(FenceState.OUTSIDE, transition.next());
            assertEquals(FenceEventType.REGION_EXIT, transition.event());
            assertEquals(FenceTransition.DERIVED_FROM_LOCATION, transition.derivedFrom());
        }

        @Test
        @DisplayName("非 PENDING 状态即便带着到期时刻也不产生事件")
        void ignoredForStableStates() {
            assertTrue(FenceStateMachine.checkPending(FenceState.INSIDE, NOW, NOW).isEmpty());
            assertTrue(FenceStateMachine.checkPending(FenceState.OUTSIDE, NOW, NOW).isEmpty());
        }
    }

    @Nested
    @DisplayName("静默超时")
    class Timeout {

        @Test
        @DisplayName("超时 6s（timeout=5000）：EXIT 且 derived_from=TIMEOUT")
        void timedOut() {
            ResolvedTolerances tol = new ResolvedTolerances(5000, 0, 0, 0, 0, 0, 0);
            Instant lastSeen = NOW.minus(Duration.ofSeconds(6));

            FenceTransition transition = FenceStateMachine.checkTimeout(
                    FenceState.INSIDE, lastSeen, tol, NOW).orElseThrow();

            assertEquals(FenceState.OUTSIDE, transition.next());
            assertEquals(FenceEventType.REGION_EXIT, transition.event());
            assertEquals(FenceTransition.DERIVED_FROM_TIMEOUT, transition.derivedFrom());
        }

        @Test
        @DisplayName("未到 timeout：不产生事件")
        void stillAlive() {
            ResolvedTolerances tol = new ResolvedTolerances(5000, 0, 0, 0, 0, 0, 0);
            Instant lastSeen = NOW.minus(Duration.ofSeconds(4));

            assertTrue(FenceStateMachine.checkTimeout(FenceState.INSIDE, lastSeen, tol, NOW).isEmpty());
        }

        @Test
        @DisplayName("timeout = -1：永不超时")
        void neverTimesOut() {
            Instant lastSeen = NOW.minus(Duration.ofDays(365));

            assertTrue(FenceStateMachine.checkTimeout(FenceState.INSIDE, lastSeen, bare(), NOW).isEmpty());
        }

        @Test
        @DisplayName("OUTSIDE / ENTERING_PENDING 不判超时（本来就没发过 ENTER）")
        void onlyForStatesThatEmittedEntry() {
            ResolvedTolerances tol = new ResolvedTolerances(1000, 0, 0, 0, 0, 0, 0);
            Instant lastSeen = NOW.minus(Duration.ofHours(1));

            assertTrue(FenceStateMachine.checkTimeout(FenceState.OUTSIDE, lastSeen, tol, NOW).isEmpty());
            assertTrue(FenceStateMachine.checkTimeout(FenceState.ENTERING_PENDING, lastSeen, tol, NOW).isEmpty());
            assertTrue(FenceStateMachine.checkTimeout(FenceState.EXITING_PENDING, lastSeen, tol, NOW).isPresent());
        }
    }

    @Test
    @DisplayName("抖动抑制：exit_tolerance 容差带内回摆不发 EXIT，全程只 1 个 ENTER")
    void jitterProducesSingleEntry() {
        // exit_tolerance=5m 把所有回摆（±1.5m）都兜在带内，带内不产生任何事件；
        // 带外的去抖由 exit_delay 管（见 delaysExitBeyondHysteresis）。这里按 GeofenceService.plan 的顺序模拟。
        ResolvedTolerances tol = new ResolvedTolerances(ResolvedTolerances.NO_TIMEOUT, 5000, 0, 0, 0, 3000, 0);
        double[] visits = {-0.5, 1.0, -1.0, 1.2, -0.8, 1.5, -1.0};

        FenceState state = FenceState.OUTSIDE;
        Instant pendingUntil = null;
        Instant now = NOW;
        int entries = 0;
        int exits = 0;
        for (double d : visits) {
            now = now.plusSeconds(1);
            // 窗口 3s、抖动周期 1s：本轮永远不会到期
            FenceTransition transition = FenceStateMachine.accept(state, d, tol);
            if (transition.event() == FenceEventType.REGION_ENTRY) {
                entries++;
            }
            if (transition.event() == FenceEventType.REGION_EXIT) {
                exits++;
            }
            if (transition.next() != state) {
                state = transition.next();
                pendingUntil = FenceStateMachine.pendingDeadline(transition, d, tol, now);
            } else if (state != FenceState.ENTERING_PENDING && state != FenceState.EXITING_PENDING) {
                pendingUntil = null;
            }
            assertTrue(FenceStateMachine.checkPending(state, pendingUntil, now).isEmpty(),
                    "本例的窗口未到，不应有到期转移");
        }

        assertEquals(FenceState.INSIDE, state, "最后一次回摆落在内侧，应回到 INSIDE");
        assertEquals(1, entries);
        assertEquals(0, exits, "容差带内的回摆不应产生任何 EXIT");
    }

    @Test
    @DisplayName("pendingDeadline：非 PENDING 的新状态返回 null")
    void noDeadlineForStableStates() {
        assertNull(FenceStateMachine.pendingDeadline(FenceTransition.enter(), -1.0, bare(), NOW));
        assertNull(FenceStateMachine.pendingDeadline(FenceTransition.stay(FenceState.INSIDE), -1.0, bare(), NOW));
    }

    @Test
    @DisplayName("pendingDeadline 结果一定在未来（窗口为正）")
    void deadlineIsInTheFuture() {
        ResolvedTolerances tol = new ResolvedTolerances(ResolvedTolerances.NO_TIMEOUT, 0, 0, 0, 0, 0, 1500);
        FenceTransition transition = FenceStateMachine.accept(FenceState.OUTSIDE, -3.0, tol);

        Instant deadline = FenceStateMachine.pendingDeadline(transition, -3.0, tol, NOW);

        assertNotNull(deadline);
        assertTrue(deadline.isAfter(NOW));
    }
}
