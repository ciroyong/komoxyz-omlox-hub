package com.komoxyz.hub.ops.support;

import com.komoxyz.hub.ops.config.OpsProperties;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 基于 Redis {@code SET NX EX} 的租约锁。
 *
 * <p>用 {@code setIfAbsent(key, owner, ttl)} 而不是"先 GET 再 SET"：两条命令之间的空隙
 * 会让两个实例同时认为自己拿到了锁。{@code SET NX EX} 是原子的，这也是设计文档 §11.2
 * 为 {@code lock:license:lease} 定下的实现。
 *
 * <p>释放时先比对 owner 再删除：锁可能已经过期并被别的实例重新拿到，直接 DEL 会误删。
 */
@Component
public class RedisLeaseLock implements LeaseLock {

    private final StringRedisTemplate redis;
    private final OpsProperties properties;

    public RedisLeaseLock(StringRedisTemplate redis, OpsProperties properties) {
        this.redis = redis;
        this.properties = properties;
    }

    @Override
    public boolean acquire(String owner, Duration ttl) {
        Boolean acquired = redis.opsForValue().setIfAbsent(properties.leaseLockKey(), owner, ttl);
        return Boolean.TRUE.equals(acquired);
    }

    @Override
    public void release(String owner) {
        String current = redis.opsForValue().get(properties.leaseLockKey());
        if (owner != null && owner.equals(current)) {
            redis.delete(properties.leaseLockKey());
        }
    }
}
