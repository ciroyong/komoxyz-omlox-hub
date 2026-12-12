package com.komoxyz.hub.ingest.domain;

/**
 * 幂等与乱序判定（七步管线的第 3 步）。
 *
 * <p>规则只有一条：<b>{@code timestamp_generated} 必须严格大于上一次被接受的值</b>。
 * 相等也丢 —— UWB 引擎重连后会把同一批点重发一遍，相等意味着"同一条数据"，
 * 再处理一次会让围栏状态机吐出重复的 ENTER 事件。
 *
 * <p>这里<b>只读不写</b>：{@code loc:last_ts} 的写入由管线在投递成功之后做。
 * 如果在这一步就写，一条投递失败的消息会把时间戳推高，导致客户端重传的
 * 同一条数据被当成乱序丢掉 —— 表现为"随机丢点，且重传无效"。
 */
public final class DedupGuard {

    private final LatestLocationStore store;

    public DedupGuard(LatestLocationStore store) {
        this.store = store;
    }

    /**
     * @param force {@code force_location_update=true} 时直接放行，不读也不约束时间戳
     * @return true 表示这条数据应当被继续处理
     */
    public boolean accepts(String providerId, long timestampMillis, boolean force) {
        if (force) {
            return true;
        }
        return store.lastTimestampMillis(providerId)
                .map(last -> timestampMillis > last)
                .orElse(true);
    }
}
