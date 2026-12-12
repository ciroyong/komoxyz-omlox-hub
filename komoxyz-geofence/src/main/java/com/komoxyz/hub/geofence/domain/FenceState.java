package com.komoxyz.hub.geofence.domain;

/**
 * 围栏四态。
 *
 * <p>两个 {@code *_PENDING} 是<b>去抖</b>用的：ENTER/EXIT 一旦发出就不能撤回，
 * 而定位在边界附近天然抖动。所有"差一点/刚出去"的位置都先落 PENDING，
 * 等确认（下一条位置或计时器到期）再产出事件。
 */
public enum FenceState {

    /** 在围栏外（含外侧容差带，但尚未满足进入条件）。 */
    OUTSIDE,

    /** 已进入但仍在确认窗口内（entry_delay 或内侧容差带），尚未发 ENTER。 */
    ENTERING_PENDING,

    /** 确认在围栏内。 */
    INSIDE,

    /** 已离开但仍在确认窗口内（exit_delay 或 tolerance_timeout），尚未发 EXIT。 */
    EXITING_PENDING
}
