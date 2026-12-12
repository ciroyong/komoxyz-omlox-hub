package com.komoxyz.hub.geofence.domain;

import java.time.Instant;

/**
 * {@code fence:state:{provider_id}} 的一个字段（= 一个围栏的状态快照）。
 *
 * <p>为什么把 {@code lastSeen} 和 {@code pendingUntil} 都显式存下来：
 * <ul>
 *   <li>{@code lastSeen}：静默超时判 EXIT 的唯一依据。设备关机后不会再有位置进来，
 *       必须能凭 Redis 里的时间判定"多久没动了"。</li>
 *   <li>{@code pendingUntil}：确认窗口的<b>绝对到期时刻</b>。存"开始时刻 + 时长"不行 ——
 *       容差参数随时可能被实体广播改掉，那时窗口该按新参数还是旧参数算？存到期时刻就没有歧义。</li>
 *   <li>{@code lastTs}：消息级幂等。故障转移时同一条位置可能被重复投递，
 *       {@code ts <= lastTs} 直接跳过，不会产生第二个 ENTER。</li>
 * </ul>
 *
 * @param state       当前状态
 * @param since       进入当前状态的时刻
 * @param lastSeen    最近一次有效位置的时刻（含 PENDING 状态）
 * @param derivedFrom 产生当前状态的事件来源（{@code LOCATION}/{@code TIMEOUT}），可为 null
 * @param pendingUntil 确认窗口到期时刻；非 PENDING 状态为 null
 * @param lastTsMillis 最近处理过的位置时间戳（毫秒），用于幂等
 */
public record FenceStateSnapshot(
        FenceState state,
        Instant since,
        Instant lastSeen,
        String derivedFrom,
        Instant pendingUntil,
        Long lastTsMillis) {

    public static FenceStateSnapshot initial(Instant now) {
        return new FenceStateSnapshot(FenceState.OUTSIDE, now, null, null, null, null);
    }
}
