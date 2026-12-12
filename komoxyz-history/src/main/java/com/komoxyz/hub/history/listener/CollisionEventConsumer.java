package com.komoxyz.hub.history.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.model.event.CollisionEvent;
import com.komoxyz.hub.history.domain.BatchBuffer;
import com.komoxyz.hub.history.domain.CollisionEventRecord;
import com.komoxyz.hub.history.support.CollisionEventRecordFactory;

import org.apache.rocketmq.spring.annotation.ConsumeMode;
import org.apache.rocketmq.spring.annotation.MessageModel;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * 消费 {@code hub_collision_event}，落 {@code collision_event}。
 *
 * <p>消费组必须与位置/围栏两个组<b>都不同</b>：复用组名会让 offset 互相覆盖
 * （同一组的分片只能在组内消费者之间分配）。这里用 {@code -collision} 后缀。
 *
 * <p>用 {@code ORDERLY}：START → COLLIDING → END 的顺序是语义，乱序会让历史回放里
 * 出现"先结束再开始"。
 *
 * <p>落库失败不阻塞其他批次：{@code BatchBuffer} 重试 3 次后 ERROR 丢弃，
 * 与 {@code fence_event} 同一策略（历史不是权威源，权威是 Redis 最新态 + WS 推送）。
 */
@Component
@RocketMQMessageListener(
        topic = "${komoxyz.history.collision-event-topic}",
        consumerGroup = "${komoxyz.history.consumer-group}-collision",
        consumeMode = ConsumeMode.ORDERLY,
        messageModel = MessageModel.CLUSTERING)
public class CollisionEventConsumer implements RocketMQListener<String> {

    private static final Logger log = LoggerFactory.getLogger(CollisionEventConsumer.class);

    private final ObjectMapper mapper;
    private final CollisionEventRecordFactory factory;
    private final BatchBuffer<CollisionEventRecord> buffer;

    public CollisionEventConsumer(ObjectMapper mapper,
                                  CollisionEventRecordFactory factory,
                                  BatchBuffer<CollisionEventRecord> collisionEventBatchBuffer) {
        this.mapper = mapper;
        this.factory = factory;
        this.buffer = collisionEventBatchBuffer;
    }

    @Override
    public void onMessage(String payload) {
        CollisionEvent event;
        try {
            event = mapper.readValue(payload, CollisionEvent.class);
        } catch (JsonProcessingException e) {
            log.error("unparseable collision event dropped: {} ({})", e.getOriginalMessage(), preview(payload));
            return;
        }
        CollisionEventRecord record = factory.from(event, OffsetDateTime.now(ZoneOffset.UTC));
        if (record == null) {
            log.warn("collision event with unusable parties dropped: id={}, payload={}",
                    event.id(), preview(payload));
            return;
        }
        if (!buffer.offer(record)) {
            log.warn("collision buffer is closed, message will be redelivered: id={}", event.id());
        }
    }

    private static String preview(String payload) {
        return payload != null && payload.length() > 300 ? payload.substring(0, 300) + "..." : payload;
    }
}
