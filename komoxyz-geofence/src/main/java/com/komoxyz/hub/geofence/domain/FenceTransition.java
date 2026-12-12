package com.komoxyz.hub.geofence.domain;

import com.komoxyz.hub.common.enums.FenceEventType;

/**
 * 一次状态转移的结果。
 *
 * <p>{@code event == null} 表示"状态变了但还没到发事件的时候"（进/出 PENDING），
 * 或"状态没变"。调用方必须按 {@link #hasEvent()} 判断，而不是拿 {@code next} 猜。
 *
 * @param next        转移后的状态
 * @param event       要产出的规范事件；无事件时为 {@code null}
 * @param derivedFrom {@code LOCATION}（由位置触发）或 {@code TIMEOUT}（静默超时）
 */
public record FenceTransition(FenceState next, FenceEventType event, String derivedFrom) {

    public static final String DERIVED_FROM_LOCATION = "LOCATION";
    public static final String DERIVED_FROM_TIMEOUT = "TIMEOUT";

    public boolean hasEvent() {
        return event != null;
    }

    /** 状态不变。 */
    public static FenceTransition stay(FenceState state) {
        return new FenceTransition(state, null, null);
    }

    /** 进入 PENDING：状态变了，但事件要等确认。 */
    public static FenceTransition pending(FenceState next) {
        return new FenceTransition(next, null, DERIVED_FROM_LOCATION);
    }

    /** 确认进入：{@code region_entry}。 */
    public static FenceTransition enter() {
        return new FenceTransition(FenceState.INSIDE, FenceEventType.REGION_ENTRY, DERIVED_FROM_LOCATION);
    }

    /** 确认离开：{@code region_exit}。 */
    public static FenceTransition exit(String derivedFrom) {
        return new FenceTransition(FenceState.OUTSIDE, FenceEventType.REGION_EXIT, derivedFrom);
    }
}
