package com.komoxyz.hub.gateway.ratelimit;

import reactor.core.publisher.Mono;

/**
 * 令牌桶的最小抽象：给 {@code RateLimitGlobalFilter} 用。
 *
 * <p>抽成接口是为了让限流 filter 的单测不依赖 Redis —— 允许 / 拒绝 / 故障三条分支
 * 都能用 mock 覆盖。真实实现见 {@link RedisTokenBucket}。
 */
public interface TokenBucket {

    /**
     * 尝试为 {@code key} 消费一个令牌。
     *
     * @return {@code true} 放行；{@code false} 超限；异常由调用方决定放行还是拒绝
     */
    Mono<Boolean> tryConsume(String key);
}
