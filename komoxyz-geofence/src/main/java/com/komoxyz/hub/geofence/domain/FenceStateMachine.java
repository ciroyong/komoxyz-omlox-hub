package com.komoxyz.hub.geofence.domain;

import java.time.Instant;
import java.util.Optional;

/**
 * 围栏状态转移的<b>唯一实现</b>：4 态 × 7 容差参数的显式转移表。
 *
 * <p>为什么不用 {@code if} 链：4 个状态里每个都有 3~4 个分支，参数还会来自
 * provider / trackable / fence 三级覆盖，写成嵌套 {@code if} 后没有人能证明
 * "抖动只产生一个 ENTER"。这里每个状态一个方法，转移表的每一行一条注释，
 * 单测按行覆盖。
 *
 * <p><b>纯函数</b>：不碰 Redis、不读时钟、不写日志。时间一律由参数传入。
 *
 * <p>三个入口的分工：
 * <ul>
 *   <li>{@link #accept}：新位置到来时的转移（不含超时）。</li>
 *   <li>{@link #checkTimeout}：静默超时（{@code timeout}），<b>由定时器驱动</b>，
 *       不依赖下一条位置 —— 设备关机后再也不发位置，只靠位置触发就永远发不出 EXIT。</li>
 *   <li>{@link #checkPending}：{@code entry_delay}/{@code exit_delay}/{@code *_timeout}
 *       这类确认窗口到期。</li>
 * </ul>
 *
 * <p><b>与任务卡的偏差</b>：卡里的 {@code accept} 带 {@code lastSeen}/{@code now} 两个参数，
 * 但它的职责（超时）已经拆给 {@code checkTimeout}，留着就是两个永远不会生效的时间参数。
 * 这里去掉它们，判定逻辑完全等价，且单测不用伪造时钟。
 *
 * <p>有符号距离 {@code d} 约定：<b>内部为负、外部为正、单位米</b>；
 * {@code d == 0}（点在边上）按<b>内部</b>处理，避免边界抖动。
 */
public final class FenceStateMachine {

    private FenceStateMachine() {
    }

    /**
     * 按新位置做一次转移。
     *
     * @param current       旧状态
     * @param signedDistance 点到围栏边界的有符号距离（米，内部为负）
     * @param tol           本次判定解析出的容差（入口解析一次，全程共用）
     */
    public static FenceTransition accept(FenceState current, double signedDistance, ResolvedTolerances tol) {
        return switch (current) {
            case OUTSIDE -> fromOutside(signedDistance, tol);
            case ENTERING_PENDING -> fromEnteringPending(signedDistance);
            case INSIDE -> fromInside(signedDistance, tol);
            case EXITING_PENDING -> fromExitingPending(signedDistance);
        };
    }

    /**
     * {@code OUTSIDE} 的转移：
     * <pre>
     * d &gt; 0                     保持 OUTSIDE（外侧容差带也还不算进来）
     * 内侧容差带且配了 entry_tolerance_timeout
     *                            ENTERING_PENDING（等确认）
     * 真正在内部且 entry_delay &gt; 0
     *                            ENTERING_PENDING（等去抖）
     * 其余（真正在内部，无延迟）  INSIDE + ENTER
     * </pre>
     */
    private static FenceTransition fromOutside(double d, ResolvedTolerances tol) {
        if (d > 0) {
            return FenceTransition.stay(FenceState.OUTSIDE);
        }
        if (inEntryToleranceBand(d, tol) && tol.entryToleranceTimeoutMs() > 0) {
            // "差一点也算进入"，但要等确认：确认窗口内又出去就什么也不发
            return FenceTransition.pending(FenceState.ENTERING_PENDING);
        }
        if (tol.entryDelayMs() > 0) {
            return FenceTransition.pending(FenceState.ENTERING_PENDING);
        }
        return FenceTransition.enter();
    }

    /**
     * {@code ENTERING_PENDING} 的转移：
     * <pre>
     * d &lt;= 0    INSIDE + ENTER，取消计时器
     * d &gt; 0     OUTSIDE，取消计时器，<b>不发事件</b>
     * </pre>
     */
    private static FenceTransition fromEnteringPending(double d) {
        if (d <= 0) {
            return FenceTransition.enter();
        }
        return FenceTransition.stay(FenceState.OUTSIDE);
    }

    /**
     * {@code INSIDE} 的转移：
     * <pre>
     * d &lt;= 0                          无事件
     * 0 &lt; d &lt;= exit_tolerance         迟滞区：tolerance_timeout &gt; 0 → EXITING_PENDING，否则保持 INSIDE
     * d &gt; exit_tolerance              配了 exit_delay / tolerance_timeout → EXITING_PENDING，否则 OUTSIDE + EXIT
     * </pre>
     *
     * <p>方向依据规范原文：{@code a location which was previously inside a fence will remain
     * within the fence when its distance to the fence is less than or equal to the given
     * tolerance} —— 迟滞带内<b>不产生任何事件</b>，`tolerance_timeout` 才是“在带内停留多久后
     * 承认真的离开”。{@code exit_delay} 管的是带外的 imminent exit（去抖），两者职责不同，
     * 不能拿 exit_delay 当带内的确认窗口。
     */
    private static FenceTransition fromInside(double d, ResolvedTolerances tol) {
        if (d <= 0) {
            return FenceTransition.stay(FenceState.INSIDE);
        }
        boolean withinExitTolerance = toMillimetres(d) <= tol.exitToleranceMm();
        if (withinExitTolerance) {
            if (tol.toleranceTimeoutMs() > 0) {
                // 带内但持续超时：到期由 checkPending 发 EXIT（这是规范给的唯一带内退出路径）
                return FenceTransition.pending(FenceState.EXITING_PENDING);
            }
            return FenceTransition.stay(FenceState.INSIDE);
        }
        if (tol.exitDelayMs() > 0 || tol.toleranceTimeoutMs() > 0) {
            return FenceTransition.pending(FenceState.EXITING_PENDING);
        }
        return FenceTransition.exit(FenceTransition.DERIVED_FROM_LOCATION);
    }

    /**
     * {@code EXITING_PENDING} 的转移：
     * <pre>
     * d &lt;= 0    INSIDE，取消计时器（不发事件：刚才那个 EXIT 本来就没发出去）
     * d &gt; 0    保持 EXITING_PENDING（含迟滞区，等计时器）
     * </pre>
     */
    private static FenceTransition fromExitingPending(double d) {
        if (d <= 0) {
            return FenceTransition.stay(FenceState.INSIDE);
        }
        return FenceTransition.stay(FenceState.EXITING_PENDING);
    }

    /**
     * 静默超时：{@code now - lastSeen > timeout} 且 timeout != -1。
     *
     * <p>只有 {@code INSIDE} / {@code EXITING_PENDING} 需要判：OUTSIDE 本来就没事件，
     * ENTERING_PENDING 还没发过 ENTER（超时只会让它继续停在未进入状态，由清理路径处理）。
     */
    public static Optional<FenceTransition> checkTimeout(FenceState current, Instant lastSeen,
                                                         ResolvedTolerances tol, Instant now) {
        if (tol.timeoutDisabled() || lastSeen == null) {
            return Optional.empty();
        }
        if (current != FenceState.INSIDE && current != FenceState.EXITING_PENDING) {
            return Optional.empty();
        }
        long elapsedMs = now.toEpochMilli() - lastSeen.toEpochMilli();
        if (elapsedMs <= tol.timeoutMs()) {
            return Optional.empty();
        }
        // derived_from=TIMEOUT：下游据此区分"真的走出去了"与"设备失联了"
        return Optional.of(FenceTransition.exit(FenceTransition.DERIVED_FROM_TIMEOUT));
    }

    /**
     * 确认窗口到期。
     *
     * @param pendingUntil {@link #pendingDeadline} 算出的到期时刻；非 PENDING 状态为 {@code null}
     */
    public static Optional<FenceTransition> checkPending(FenceState current, Instant pendingUntil, Instant now) {
        if (pendingUntil == null || now.isBefore(pendingUntil)) {
            return Optional.empty();
        }
        return switch (current) {
            case ENTERING_PENDING -> Optional.of(FenceTransition.enter());
            // 卡里明确 EXIT 由计时器到期产生时 derived_from 仍是 LOCATION
            case EXITING_PENDING -> Optional.of(FenceTransition.exit(FenceTransition.DERIVED_FROM_LOCATION));
            default -> Optional.empty();
        };
    }

    /**
     * 算出新状态的确认窗口到期时刻。
     *
     * <p>窗口长度取决于<b>落在哪条转移上</b>，所以不能只看状态：
     * 内侧容差带用 {@code entry_tolerance_timeout}，真正进入用 {@code entry_delay}；
     * 外侧迟滞带用 {@code tolerance_timeout}（带内保持多久才算真的离开），
     * 带外（超出容差）用 {@code exit_delay}；只配了 {@code tolerance_timeout} 时用它兼容。
     *
     * @return 到期时刻；不需要计时器（直接产出事件的转移）返回 {@code null}
     */
    public static Instant pendingDeadline(FenceTransition transition, double signedDistance,
                                          ResolvedTolerances tol, Instant now) {
        long windowMs;
        switch (transition.next()) {
            case ENTERING_PENDING -> windowMs = safePositive(inEntryToleranceBand(signedDistance, tol)
                    ? tol.entryToleranceTimeoutMs()
                    : tol.entryDelayMs());
            case EXITING_PENDING -> {
                boolean withinExitTolerance = toMillimetres(signedDistance) <= tol.exitToleranceMm();
                // 带内：只有 tolerance_timeout 能确认退出；带外：exit_delay 优先，缺省回落到 tolerance_timeout
                windowMs = withinExitTolerance
                        ? safePositive(tol.toleranceTimeoutMs())
                        : safePositive(tol.exitDelayMs() > 0 ? tol.exitDelayMs() : tol.toleranceTimeoutMs());
            }
            default -> windowMs = 0L;
        }
        return windowMs > 0 ? now.plusMillis(windowMs) : null;
    }

    /** 内侧容差带：{@code -entry_tolerance <= d <= 0}（d 为负，比较转成毫米）。 */
    private static boolean inEntryToleranceBand(double d, ResolvedTolerances tol) {
        return d <= 0 && -toMillimetres(d) <= tol.entryToleranceMm();
    }

    private static long toMillimetres(double meters) {
        return Math.round(meters * 1000.0);
    }

    private static long safePositive(long value) {
        return Math.max(value, 0L);
    }
}
