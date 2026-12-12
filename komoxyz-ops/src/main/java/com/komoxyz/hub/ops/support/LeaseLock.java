package com.komoxyz.hub.ops.support;

import java.time.Duration;

/**
 * 租约续签用的分布式锁。
 *
 * <p>为什么抽象成接口：{@code GET /license/lease} 的核心语义是"同一时刻只能有一个实例续签"，
 * 这条语义值得被单测覆盖，但单测不该启动 Redis。把锁收敛成一个两方法的接缝，
 * 竞争场景就能用一行桩实现验证（返回 {@code false} → 必须 409）。
 */
public interface LeaseLock {

    /**
     * 尝试获取锁。
     *
     * @param owner 持有者标识（本实例 UUID）
     * @param ttl   锁存活时间；进程崩溃后到点自动释放
     * @return true 表示获取成功
     */
    boolean acquire(String owner, Duration ttl);

    /** 释放锁；只释放自己持有的那把（避免误删别的实例刚拿到的锁）。 */
    void release(String owner);
}
