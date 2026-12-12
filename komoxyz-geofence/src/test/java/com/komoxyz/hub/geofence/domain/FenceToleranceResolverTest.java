package com.komoxyz.hub.geofence.domain;

import com.komoxyz.hub.common.enums.ProviderType;
import com.komoxyz.hub.common.enums.TrackableType;
import com.komoxyz.hub.common.model.entity.Fence;
import com.komoxyz.hub.common.model.entity.LocationProvider;
import com.komoxyz.hub.common.model.entity.Trackable;
import com.komoxyz.hub.common.model.geo.FenceRegion;
import com.komoxyz.hub.common.model.geo.Point;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 七参数优先级链：{@code Provider > Trackable > Fence}。
 *
 * <p>两个容易写错的点：{@code entry_tolerance} <b>只有 Fence 有</b>；
 * 规范里 timeout/delay 是毫秒、tolerance 是米，内部必须分成两套单位。
 */
class FenceToleranceResolverTest {

    private static final UUID ZONE = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Test
    @DisplayName("provider 设了 exit_tolerance：以它为准，忽略 trackable/fence")
    void providerWins() {
        ResolvedTolerances tol = FenceToleranceResolver.resolve(
                provider(1.0, null, null), trackable(2.0, null, null), fence(3.0, 0.5, null));

        assertEquals(1000, tol.exitToleranceMm());
    }

    @Test
    @DisplayName("provider 缺省 → trackable 生效")
    void trackableWinsOverFence() {
        ResolvedTolerances tol = FenceToleranceResolver.resolve(
                null, trackable(2.0, null, null), fence(3.0, 0.5, null));

        assertEquals(2000, tol.exitToleranceMm());
    }

    @Test
    @DisplayName("provider/trackable 都缺省 → fence 生效")
    void fenceIsFallback() {
        ResolvedTolerances tol = FenceToleranceResolver.resolve(
                null, null, fence(3.0, 0.5, null));

        assertEquals(3000, tol.exitToleranceMm());
    }

    @Test
    @DisplayName("entry_tolerance 只来自 Fence（trackable/provider 根本没有这个字段）")
    void entryToleranceOnlyFromFence() {
        ResolvedTolerances withFence = FenceToleranceResolver.resolve(
                provider(null, null, null), trackable(null, null, null), fence(null, 1.5, null));
        ResolvedTolerances withoutFence = FenceToleranceResolver.resolve(
                provider(null, null, null), trackable(null, null, null), fence(null, null, null));

        assertEquals(1500, withFence.entryToleranceMm());
        assertEquals(0, withoutFence.entryToleranceMm());
    }

    @Test
    @DisplayName("timeout 是毫秒，且 -1 表示永不超时")
    void timeoutIsMillisAndNegativeMeansNever() {
        assertEquals(5000, FenceToleranceResolver.resolve(
                provider(null, null, 5000d), null, fence(null, null, null)).timeoutMs());
        assertTrue(FenceToleranceResolver.resolve(
                provider(null, null, -1d), null, fence(null, null, null)).timeoutDisabled());
        // 脏数据（-500）也收敛成"永不超时"，不能变成"每条位置都超时"
        assertTrue(FenceToleranceResolver.resolve(
                provider(null, null, -500d), null, fence(null, null, null)).timeoutDisabled());
    }

    @Test
    @DisplayName("delay 是毫秒，不做米→毫米换算")
    void delayIsMillis() {
        ResolvedTolerances tol = FenceToleranceResolver.resolve(
                null, null, fence(null, null, new double[]{1500d, 2500d}));

        assertEquals(1500, tol.exitDelayMs());
        assertEquals(2500, tol.entryDelayMs());
    }

    @Test
    @DisplayName("负容差是脏数据：钳成 0（负的迟滞带会让 EXIT 永远判不出来）")
    void negativeToleranceClampedToZero() {
        ResolvedTolerances tol = FenceToleranceResolver.resolve(
                null, null, fence(-3.0, -1.0, null));

        assertEquals(0, tol.exitToleranceMm());
        assertEquals(0, tol.entryToleranceMm());
    }

    @Test
    @DisplayName("负 delay 钳成 0，而不是让确认窗口倒退")
    void negativeDelayClampedToZero() {
        ResolvedTolerances tol = FenceToleranceResolver.resolve(
                null, null, fence(null, null, new double[]{-100d, -200d}));

        assertEquals(0, tol.exitDelayMs());
        assertEquals(0, tol.entryDelayMs());
    }

    @Test
    @DisplayName("全部缺省：timeout=-1、其余 0（永不退出而不是立刻退出）")
    void allDefaults() {
        ResolvedTolerances tol = FenceToleranceResolver.resolve(null, null, fence(null, null, null));

        assertEquals(ResolvedTolerances.NO_TIMEOUT, tol.timeoutMs());
        assertEquals(0, tol.exitToleranceMm());
        assertEquals(0, tol.toleranceTimeoutMs());
        assertEquals(0, tol.entryToleranceTimeoutMs());
    }

    /** provider(exitTolerance, toleranceTimeout, timeout)；其余参数留空。 */
    private static LocationProvider provider(Double exitTolerance, Double toleranceTimeout, Double timeout) {
        return new LocationProvider("aa:bb:cc:dd:ee:ff", ProviderType.UWB, "provider", null,
                timeout, exitTolerance, toleranceTimeout, null, null, null, null);
    }

    /** trackable(exitTolerance, toleranceTimeout, timeout)；其余参数留空。 */
    private static Trackable trackable(Double exitTolerance, Double toleranceTimeout, Double timeout) {
        return new Trackable(UUID.randomUUID(), TrackableType.OMLOX, "trackable", null, null, null,
                timeout, exitTolerance, toleranceTimeout, null, null, null, null, null, null, null, null, null);
    }

    /** fence(exitTolerance, entryTolerance, [exitDelay, entryDelay])。 */
    private static Fence fence(Double exitTolerance, Double entryTolerance, double[] delays) {
        Double exitDelay = delays == null ? null : delays[0];
        Double entryDelay = delays == null ? null : delays[1];
        return new Fence(UUID.randomUUID(), new FenceRegion.PointRegion(Point.of(0, 0)), 10.0, null, null,
                null, "fence", null, exitTolerance, entryTolerance, null, null, exitDelay, entryDelay,
                "local", ZONE, null, null);
    }
}
