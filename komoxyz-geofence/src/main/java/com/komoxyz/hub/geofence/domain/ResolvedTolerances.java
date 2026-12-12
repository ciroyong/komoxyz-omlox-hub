package com.komoxyz.hub.geofence.domain;

/**
 * 七个容差参数在一次判定里的<b>最终取值</b>。
 *
 * <p>内部统一用 {@code long}：时间毫秒、距离毫米。状态机里有大量
 * {@code d <= exit_tolerance} 这类比较，用 {@code double} 存参数会让
 * "刚好等于"变成"差一个 ulp"，抖动抑制就会失真。
 *
 * <p>这个对象在 {@code GeofenceService} 入口<b>只解析一次</b>，然后整条判定链共用；
 * 每个分支各取一次参会出现"同一次判定用了不同超时"的事故。
 *
 * @param timeoutMs              多久没收到位置判 EXIT；{@code -1} = 永不超时
 * @param exitToleranceMm        必须离开边界多远才算退出（外侧迟滞带）
 * @param entryToleranceMm       内侧容差带宽度；<b>只有 Fence 有这个字段</b>
 * @param toleranceTimeoutMs     在外侧容差区停留多久后确认退出
 * @param entryToleranceTimeoutMs 在内侧容差带停留多久后确认进入
 * @param exitDelayMs            EXIT 事件延迟发送（去抖）
 * @param entryDelayMs           ENTER 事件延迟发送（去抖）
 */
public record ResolvedTolerances(
        long timeoutMs,
        long exitToleranceMm,
        long entryToleranceMm,
        long toleranceTimeoutMs,
        long entryToleranceTimeoutMs,
        long exitDelayMs,
        long entryDelayMs) {

    /** 规范用负数表示"没有超时"，这里固定成 -1，比较时只判符号。 */
    public static final long NO_TIMEOUT = -1L;

    public double exitToleranceMeters() {
        return exitToleranceMm / 1000.0;
    }

    public double entryToleranceMeters() {
        return entryToleranceMm / 1000.0;
    }

    public boolean timeoutDisabled() {
        return timeoutMs < 0;
    }
}
