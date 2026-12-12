package com.komoxyz.hub.ingest.domain;

import com.komoxyz.hub.ingest.support.NormalizedLocationMessage;

/**
 * 归一化位置的投递出口。
 *
 * <p><b>必须顺序发送</b>（key = {@code providerId}）：geofence 的围栏状态机有状态，
 * 同一 provider 的位置乱序到达会算出错误的 ENTER/EXIT 序列。
 * 所以实现里只能用 {@code syncSendOrderly}，禁止 {@code syncSend}。
 */
public interface LocationPublisher {

    /**
     * 同步顺序发送。
     *
     * @throws RuntimeException 重试耗尽后抛出，由管线转成 503 让上报方重传
     */
    void publish(NormalizedLocationMessage message, String hashKey);
}
