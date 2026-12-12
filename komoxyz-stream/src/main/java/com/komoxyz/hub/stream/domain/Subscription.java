package com.komoxyz.hub.stream.domain;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 一个订阅：会话 + topic + 过滤/投影参数。
 *
 * <p>{@code id} 是全局递增的 {@code long}，<b>跨 topic 唯一</b>。不能用 topic 当取消的键：
 * 同一 topic 允许建多个订阅（不同 crs、不同 id 过滤），按 topic 取消会把别人的一起杀掉。
 *
 * @param params 原样保留客户端传的参数（{@code crs} / {@code provider_id} / ...），
 *               过滤与投影都在每次匹配时读它，不在订阅期固化
 */
public record Subscription(
        long id,
        String sessionId,
        String topic,
        Map<String, String> params,
        OffsetDateTime createdAt) {

    public Subscription {
        params = params == null ? Map.of() : Map.copyOf(params);
    }

    public String param(String name) {
        return params.get(name);
    }
}
