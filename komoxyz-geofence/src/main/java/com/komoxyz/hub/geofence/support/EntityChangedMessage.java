package com.komoxyz.hub.geofence.support;

import com.fasterxml.jackson.annotation.JsonAlias;

import java.time.Instant;

/**
 * {@code hub_entity_changed} 的消息体（只读视图）。
 *
 * <p><b>必须带 aliases</b>：entity 用 {@code RocketMQTemplate.syncSend(topic, pojo)}
 * 发的是 POJO，序列化走的是 rocketmq-spring 自带的 ObjectMapper（<b>默认 camelCase</b>），
 * 而本服务注入的是 common 的 SNAKE_CASE mapper。不加 alias 时 {@code entityType}
 * 会读成 null，围栏索引<b>永远不重建</b>——改了围栏却一直按旧几何判定，
 * 而且没有任何报错（T04 已在 ingest 上踩过同一个坑）。
 *
 * @param id 受影响的实体 id；{@code "*"} 表示整表变动
 */
public record EntityChangedMessage(
        @JsonAlias("entityType") String entityType,
        String id,
        Long version,
        String op,
        @JsonAlias("occurredAt") Instant occurredAt) {

    public boolean clearsAll() {
        return "*".equals(id);
    }
}
