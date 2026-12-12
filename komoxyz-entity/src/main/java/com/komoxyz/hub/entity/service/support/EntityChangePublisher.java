package com.komoxyz.hub.entity.service.support;

import com.komoxyz.hub.entity.domain.EntityChangedMessage;

import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * 缓存失效广播。
 *
 * <p>顺序不可反：先写库成功、再发消息。反过来会出现"缓存失效了但库没写成"，
 * 下游会比之前更久地持有脏数据。
 *
 * <p>发送失败<b>不抛异常</b>：消息丢了有 TTL 兜底（Redis 快照会过期重建），
 * 而让业务请求因广播失败而回滚，是把可用性问题放大成数据一致性问题。
 */
@Component
public class EntityChangePublisher {

    /**
     * RocketMQ 的 topic 名只允许 {@code ^[%|a-zA-Z0-9_-]+$}。
     *
     * <p>不能写成 {@code hub.entity.changed}：客户端会在发送前直接抛
     * {@code MQClientException: The specified topic[...] contains illegal characters}，
     * 且发送失败被吞掉，表现为「每次写操作都刷 syncSend failed，但接口一直 200」——
     * 广播从来没成功过，只能靠 TTL 兜底。因此统一用下划线。
     */
    public static final String TOPIC = "hub_entity_changed";

    private static final Logger log = LoggerFactory.getLogger(EntityChangePublisher.class);

    private final RocketMQTemplate rocketMq;

    public EntityChangePublisher(RocketMQTemplate rocketMq) {
        this.rocketMq = rocketMq;
    }

    public void publish(String entityType, String id, Long version, String op) {
        EntityChangedMessage message = new EntityChangedMessage(entityType, id, version, op, Instant.now());
        try {
            rocketMq.syncSend(TOPIC, message);
        } catch (RuntimeException e) {
            log.error("failed to publish {} for {} {} (version={}, op={}), downstream will rely on TTL",
                    TOPIC, entityType, id, version, op, e);
        }
    }
}
