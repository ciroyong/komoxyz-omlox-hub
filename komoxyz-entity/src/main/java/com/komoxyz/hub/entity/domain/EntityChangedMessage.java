package com.komoxyz.hub.entity.domain;

import java.time.Instant;

/**
 * {@code hub_entity_changed} 的消息体。
 *
 * <p>{@code id="*"} 表示全量清空（对应 {@code DELETE /{entity}}），
 * 下游收到后必须丢弃本地缓存并全量重建 —— 单条 id 的失效语义在这里不够用。
 *
 * <p>topic 必须用下划线：{@code hub.entity.changed} 里的点号会被 RocketMQ 客户端
 * 以 "contains illegal characters" 拒绝，而广播失败是被吞掉的（见 EntityChangePublisher）。
 *
 * @param op create | update | delete
 */
public record EntityChangedMessage(
        String entityType,
        String id,
        Long version,
        String op,
        Instant occurredAt) {
}
