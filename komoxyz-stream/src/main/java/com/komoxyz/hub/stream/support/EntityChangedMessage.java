package com.komoxyz.hub.stream.support;

import com.fasterxml.jackson.annotation.JsonAlias;

import java.time.Instant;

/**
 * {@code hub_entity_changed} 的消息体（只读视图）。
 *
 * <p><b>必须带 aliases</b>：entity 用 {@code RocketMQTemplate.syncSend(topic, pojo)} 发的是 POJO，
 * 序列化走 rocketmq-spring 自带的 ObjectMapper（<b>默认 camelCase</b>），而本服务注入的是
 * common 的 SNAKE_CASE mapper。不加 alias 时 {@code entityType} 读成 null，
 * zone 快照<b>永远不失效</b>——改了标定却一直按旧参数投影，且没有任何报错。
 *
 * @param id {@code "*"} 表示整表变动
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
