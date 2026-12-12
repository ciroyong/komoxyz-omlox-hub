package com.komoxyz.hub.stream.domain;

import java.util.Map;

/**
 * 入站命令（客户端 → 服务端）。
 *
 * <p>两种事件共用一条记录：{@code subscribe} 用 {@code topic}+{@code params}，
 * {@code unsubscribe} 用 {@code subscription_id}。分成两个类型只会让解析多一次分支，
 * 而校验逻辑本来就要写在同一个地方（都要回 error 且不断连）。
 *
 * <p>反序列化按 common 的 SNAKE_CASE mapper 走：{@code subscription_id} → {@code subscriptionId}。
 */
public record WsCommand(String event, String topic, Map<String, String> params, Long subscriptionId) {

    public static final String EVENT_SUBSCRIBE = "subscribe";
    public static final String EVENT_UNSUBSCRIBE = "unsubscribe";
}
