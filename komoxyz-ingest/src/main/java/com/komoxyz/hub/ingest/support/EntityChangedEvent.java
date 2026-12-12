package com.komoxyz.hub.ingest.support;

import com.fasterxml.jackson.annotation.JsonAlias;

import java.time.Instant;

/**
 * {@code hub_entity_changed} 的消息体在 ingest 侧的投影。
 *
 * <p>为什么不直接复用 entity 模块的 record：模块依赖是单向的
 * （common ← 各服务），ingest 不能依赖 komoxyz-entity。这里只声明自己需要的形状，
 * 字段名必须与 entity 的 {@code EntityChangedMessage} 逐字一致。
 *
 * <p><b>为什么带 aliases</b>：entity 用 {@code RocketMQTemplate} 发 POJO，序列化走的是
 * rocketmq-spring 自带的 ObjectMapper（<b>默认 camelCase</b>），而本服务注入的是 common 的
 * SNAKE_CASE mapper。不加 alias 时 {@code entityType} 会被读成 null，监听器静默 return ——
 * 广播看似"成功"，缓存却永不失效，只能等 60s TTL。
 *
 * @param op      create | update | delete
 * @param id      实体主键；{@code "*"} 表示该实体被清空全表
 * @param version 实体版本号，可为 null（规则集广播不带版本）
 */
public record EntityChangedEvent(
        @JsonAlias("entityType") String entityType,
        String id,
        Long version,
        String op,
        @JsonAlias("occurredAt") Instant occurredAt) {

    public boolean clearsAll() {
        return "*".equals(id);
    }
}
