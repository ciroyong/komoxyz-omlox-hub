package com.komoxyz.hub.ops.config;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * 本 hub 实例的身份与启动时刻。
 *
 * <p>{@code hub_instance_id} 唯一标识"本进程是谁"。这里在进程启动时生成一次 UUID：
 * 重启即换新 id，旧实例的身份不会被复用，便于在日志与 {@code /health/system}
 * 里区分是哪一个进程在回答。
 *
 * <p>{@code startedAt} 供 {@code GET /health/system} 计算 uptime。用 {@link Clock}
 * 而不是直接 {@code Instant.now()}，单测可以把时间钉死。
 */
public final class HubInstance {

    private final UUID id;
    private final Instant startedAt;

    public HubInstance(Clock clock) {
        this.id = UUID.randomUUID();
        this.startedAt = clock.instant();
    }

    public UUID id() {
        return id;
    }

    public Instant startedAt() {
        return startedAt;
    }

    /** uptime 秒数；系统时钟回拨时不返回负数。 */
    public long uptimeSeconds(Clock clock) {
        long seconds = java.time.Duration.between(startedAt, clock.instant()).toSeconds();
        return Math.max(0L, seconds);
    }
}
