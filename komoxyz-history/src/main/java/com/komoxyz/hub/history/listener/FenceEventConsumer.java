package com.komoxyz.hub.history.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.history.domain.BatchBuffer;
import com.komoxyz.hub.history.domain.FenceEventRecord;
import com.komoxyz.hub.history.support.FenceEventMessageView;
import com.komoxyz.hub.history.support.FenceEventRecordFactory;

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
 * 消费 {@code hub_fence_event}，落 {@code fence_event}。
 *
 * <p>消费组必须与位置消费组<b>不同</b>：同一组意味着两个消费者分的是同一个 topic 的分片，
 * 而它们是两个 topic + 两套缓冲，复用组名会让 offset 互相覆盖（启动时报
 * {@code consumer group has been created before} 或静默错位）。
 *
 * <p>用 {@code ORDERLY}：同一 provider 的 ENTER/EXIT 必须按发生顺序入库，
 * 否则"先出后进"在历史回放里会变成穿墙。分区键是 {@code provider_id}（geofence 发送时指定）。
 */
@Component
@RocketMQMessageListener(
        topic = "${komoxyz.history.fence-event-topic}",
        consumerGroup = "${komoxyz.history.consumer-group}-fence",
        consumeMode = ConsumeMode.ORDERLY,
        messageModel = MessageModel.CLUSTERING)
public class FenceEventConsumer implements RocketMQListener<String> {

    private static final Logger log = LoggerFactory.getLogger(FenceEventConsumer.class);

    private final ObjectMapper mapper;
    private final FenceEventRecordFactory factory;
    private final BatchBuffer<FenceEventRecord> buffer;

    public FenceEventConsumer(ObjectMapper mapper,
                              FenceEventRecordFactory factory,
                              BatchBuffer<FenceEventRecord> fenceEventBatchBuffer) {
        this.mapper = mapper;
        this.factory = factory;
        this.buffer = fenceEventBatchBuffer;
    }

    @Override
    public void onMessage(String payload) {
        FenceEventMessageView message;
        try {
            message = mapper.readValue(payload, FenceEventMessageView.class);
        } catch (JsonProcessingException e) {
            log.error("unparseable fence event dropped: {}", e.getOriginalMessage());
            return;
        }
        if (message.fenceId() == null) {
            log.error("fence event missing fence_id dropped: {}", payload);
            return;
        }
        FenceEventRecord record = factory.from(message, OffsetDateTime.now(ZoneOffset.UTC));
        if (record == null) {
            log.warn("fence event with unsupported event_type dropped: type={}, fence={}",
                    message.eventType(), message.fenceId());
            return;
        }
        if (!buffer.offer(record)) {
            log.warn("fence event buffer is closed, message will be redelivered: fence={}", message.fenceId());
        }
    }
}
