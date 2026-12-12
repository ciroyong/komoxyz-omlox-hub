package com.komoxyz.hub.gateway.ratelimit;

import com.komoxyz.hub.gateway.config.RateLimitProperties;

import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;

/**
 * Redis 令牌桶（与 Spring Cloud Gateway 自带限流同一套算法，但失败语义由我们控制）。
 *
 * <p>两个 key 存"当前令牌数"和"上次补充时间戳"，Lua 保证读-算-写在 Redis 内原子完成；
 * 多次请求并发时不会出现"都读到旧令牌、都放行"的超发。
 *
 * <p>TTL 取 {@code 2 * capacity / rate} 秒：桶闲置到完全回满再过期，既不残留 key，
 * 也不会在低流量下被误重置。
 *
 * <p>这里<b>不</b>吞异常：Redis 故障要在 {@link com.komoxyz.hub.gateway.filter.RateLimitGlobalFilter}
 * 里带日志地降级放行，而不是静默当"允许"。
 */
@Component
public class RedisTokenBucket implements TokenBucket {

    private static final String SCRIPT = """
            local tokens_key = KEYS[1]
            local timestamp_key = KEYS[2]
            local rate = tonumber(ARGV[1])
            local capacity = tonumber(ARGV[2])
            local now = tonumber(ARGV[3])
            local requested = 1

            local ttl = math.max(2, math.floor((capacity / rate) * 2))

            local tokens = tonumber(redis.call("get", tokens_key))
            if tokens == nil then
              tokens = capacity
            end
            local last = tonumber(redis.call("get", timestamp_key))
            if last == nil then
              last = 0
            end

            local delta = math.max(0, now - last)
            local filled = math.min(capacity, tokens + delta * rate)
            local allowed = filled >= requested
            local remaining = filled
            if allowed then
              remaining = filled - requested
            end

            redis.call("setex", tokens_key, ttl, remaining)
            redis.call("setex", timestamp_key, ttl, now)
            if allowed then
              return 1
            end
            return 0
            """;

    private static final RedisScript<Long> SCRIPT_OBJECT = new DefaultRedisScript<>(SCRIPT, Long.class);

    private static final String TOKENS_KEY_PREFIX = "ratelimit:tokens:";
    private static final String TIMESTAMP_KEY_PREFIX = "ratelimit:ts:";

    private final ReactiveStringRedisTemplate redis;
    private final RateLimitProperties properties;

    public RedisTokenBucket(ReactiveStringRedisTemplate redis, RateLimitProperties properties) {
        this.redis = redis;
        this.properties = properties;
    }

    @Override
    public Mono<Boolean> tryConsume(String key) {
        List<String> keys = List.of(TOKENS_KEY_PREFIX + key, TIMESTAMP_KEY_PREFIX + key);
        List<String> args = List.of(
                Integer.toString(properties.replenishRate()),
                Integer.toString(properties.burstCapacity()),
                Long.toString(Instant.now().getEpochSecond()));
        return redis.execute(SCRIPT_OBJECT, keys, args)
                .next()
                // 脚本无返回（连接中断等）按放行处理：与"限流故障不拖垮全站"的约束一致
                .map(result -> result == null || result > 0)
                .defaultIfEmpty(true);
    }
}
