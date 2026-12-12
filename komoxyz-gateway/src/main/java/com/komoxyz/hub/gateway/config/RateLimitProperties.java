package com.komoxyz.hub.gateway.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 限流配置：是否启用 + 令牌桶速率/容量。
 *
 * <p>不用 Gateway 自带的 {@code RequestRateLimiter} 路由过滤器，因为它把 Redis 异常直接
 * 冒泡成 500 —— 违反"限流组件故障不能拖垮全站"的约束。见
 * {@link com.komoxyz.hub.gateway.filter.RateLimitGlobalFilter}。
 *
 * @param enabled       关掉后所有请求直通（本地压测 / 排查限流误伤时用）
 * @param replenishRate 每秒补充的令牌数
 * @param burstCapacity 桶容量。小于 {@code replenishRate} 会让桶一创建就"负配额"，构造器里抬平
 */
@ConfigurationProperties(prefix = "komoxyz.gateway.rate-limit")
public record RateLimitProperties(boolean enabled, int replenishRate, int burstCapacity) {

    public static final int DEFAULT_REPLENISH_RATE = 100;
    public static final int DEFAULT_BURST_CAPACITY = 200;

    public RateLimitProperties {
        if (replenishRate <= 0) {
            replenishRate = DEFAULT_REPLENISH_RATE;
        }
        if (burstCapacity <= 0) {
            burstCapacity = DEFAULT_BURST_CAPACITY;
        }
        if (burstCapacity < replenishRate) {
            burstCapacity = replenishRate;
        }
    }
}
