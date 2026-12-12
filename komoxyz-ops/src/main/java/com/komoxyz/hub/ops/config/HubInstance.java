package com.komoxyz.hub.ops.config;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * 本 hub 实例的身份与启动时刻。
 *
 * <p>{@code hub_instance_id} 是 {@code Lease} 的必填字段，规范要求它唯一标识"是谁在续租"。
 * 这里在进程启动时生成一次 UUID：重启即变，正是租约想要的效果——新实例必须重新登记，
 * 不能让旧实例的身份被复用。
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
