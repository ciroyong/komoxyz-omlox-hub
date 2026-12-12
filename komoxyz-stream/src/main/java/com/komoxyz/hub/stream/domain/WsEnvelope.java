package com.komoxyz.hub.stream.domain;

import java.util.List;

/**
 * omlox socket 信封。
 *
 * <p>四类出站帧：
 * <pre>
 * {"event":"subscribed","topic":"locations","subscription_id":1}
 * {"event":"message","topic":"locations","subscription_id":1,"payload":[{...}]}
 * {"event":"unsubscribed","subscription_id":1}
 * {"event":"error","message":"unknown topic: xxx"}
 * </pre>
 *
 * <p><b>{@code payload} 恒为数组</b>：客户端一律按数组解析，单条时返回对象会直接崩。
 * 这里用 {@code List<Object>} 从类型上锁死，序列化阶段就不可能退化成对象。
 * 反过来也成立：空结果不发帧（发一个空数组等于让客户端白白解析一次）。
 *
 * <p>{@code error} 帧<b>不关连接</b>：一个拼错的 topic 不该让整个会话重建，
 * 客户端可以继续订阅别的 topic。
 */
public record WsEnvelope(String event, String topic, Long subscriptionId, List<Object> payload, String message) {

    public static final String EVENT_SUBSCRIBED = "subscribed";
    public static final String EVENT_UNSUBSCRIBED = "unsubscribed";
    public static final String EVENT_MESSAGE = "message";
    public static final String EVENT_ERROR = "error";

    public static WsEnvelope subscribed(Subscription subscription) {
        return new WsEnvelope(EVENT_SUBSCRIBED, subscription.topic(), subscription.id(), null, null);
    }

    public static WsEnvelope unsubscribed(long subscriptionId) {
        return new WsEnvelope(EVENT_UNSUBSCRIBED, null, subscriptionId, null, null);
    }

    public static WsEnvelope message(Subscription subscription, List<Object> payload) {
        return new WsEnvelope(EVENT_MESSAGE, subscription.topic(), subscription.id(), List.copyOf(payload), null);
    }

    public static WsEnvelope error(String message) {
        return new WsEnvelope(EVENT_ERROR, null, null, null, message);
    }
}
