package com.komoxyz.hub.geofence.domain;

import com.komoxyz.hub.common.model.entity.Fence;
import com.komoxyz.hub.common.model.entity.LocationProvider;
import com.komoxyz.hub.common.model.entity.Trackable;

/**
 * 七个容差参数的优先级链解析：{@code Provider > Trackable > Fence}。
 *
 * <p>三个数据源都可能是 {@code null}：provider 可能从未在 entity 建档
 * （现场先接线后建卡是常态），trackable 可能没绑定，围栏字段也可能缺省。
 * 这里统一落到"规范缺省值"，而不是抛异常 —— 围栏判定不该因为一个可选参数缺失就整条位置失败。
 *
 * <p><b>{@code entry_tolerance} 只能来自 Fence</b>：Trackable / LocationProvider 的模型里
 * 就没有这个字段（规范如此）。硬要在别处找，只会写出永远取不到的分支。
 *
 * <p>单位：规范里 timeout / delay 是<b>毫秒</b>，tolerance 是<b>米</b>；
 * 返回值统一换算成毫秒与毫米。
 */
public final class FenceToleranceResolver {

    private FenceToleranceResolver() {
    }

    public static ResolvedTolerances resolve(LocationProvider provider, Trackable trackable, Fence fence) {
        Double timeout = pick(provider == null ? null : provider.fenceTimeout(),
                trackable == null ? null : trackable.fenceTimeout(),
                fence.timeout());
        Double exitTolerance = pick(provider == null ? null : provider.exitTolerance(),
                trackable == null ? null : trackable.exitTolerance(),
                fence.exitTolerance());
        Double toleranceTimeout = pick(provider == null ? null : provider.toleranceTimeout(),
                trackable == null ? null : trackable.toleranceTimeout(),
                fence.toleranceTimeout());
        Double entryToleranceTimeout = pick(provider == null ? null : provider.entryToleranceTimeout(),
                trackable == null ? null : trackable.entryToleranceTimeout(),
                fence.entryToleranceTimeout());
        Double exitDelay = pick(provider == null ? null : provider.exitDelay(),
                trackable == null ? null : trackable.exitDelay(),
                fence.exitDelay());
        Double entryDelay = pick(provider == null ? null : provider.entryDelay(),
                trackable == null ? null : trackable.entryDelay(),
                fence.entryDelay());

        return new ResolvedTolerances(
                millis(timeout, ResolvedTolerances.NO_TIMEOUT),
                millimetres(exitTolerance),
                // 只有围栏有 entry_tolerance，不参与优先级链
                millimetres(fence.entryTolerance()),
                millis(toleranceTimeout, 0L),
                millis(entryToleranceTimeout, 0L),
                millis(exitDelay, 0L),
                millis(entryDelay, 0L));
    }

    private static Double pick(Double provider, Double trackable, Double fence) {
        if (provider != null) {
            return provider;
        }
        return trackable != null ? trackable : fence;
    }

    /** 时间：已经是毫秒。负值一律收敛为"永不超时"（-1），其余负数是脏数据。 */
    private static long millis(Double value, long defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        long rounded = Math.round(value);
        if (rounded < 0) {
            return defaultValue < 0 ? ResolvedTolerances.NO_TIMEOUT : 0L;
        }
        return rounded;
    }

    /** 距离：米 → 毫米。负容差是脏数据，钳成 0（负容差会让迟滞带反向，判不出 EXIT）。 */
    private static long millimetres(Double meters) {
        if (meters == null) {
            return 0L;
        }
        long rounded = Math.round(meters * 1000.0);
        return Math.max(rounded, 0L);
    }
}
