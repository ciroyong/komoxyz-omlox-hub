package com.komoxyz.hub.stream.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.model.event.FenceEvent;
import com.komoxyz.hub.stream.mqtt.MqttPublisher;
import com.komoxyz.hub.stream.service.BroadcastService;

import org.apache.rocketmq.spring.annotation.ConsumeMode;
import org.apache.rocketmq.spring.annotation.MessageModel;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 消费 {@code hub_fence_event}。
 *
 * <p><b>ORDERLY</b>（与位置流的 CONCURRENTLY 不同）：ENTER 与 EXIT 的顺序是语义的一部分。
 * 并发消费会把同一 provider 的 ENTER/EXIT 分给两个线程，客户端可能先看到 EXIT 再看到 ENTER，
 * 结果是"人明明在里面，界面显示已经走了"。geofence 是按 {@code provider_id} 顺序发的，
 * 这里必须按同样方式收。
 *
 * <p>独立 consumer group（{@code -fence}）：同一个组订阅两个 topic 会共享队列分配与重试队列，
 * 位置流一侧积压会拖住事件流 —— 而事件流延迟比位置流延迟更不可接受。
 */
@Component
@RocketMQMessageListener(
        topic = "${komoxyz.stream.fence-event-topic}",
        consumerGroup = "${komoxyz.stream.consumer-group}-${komoxyz.stream.instance-id}-fence",
        consumeMode = ConsumeMode.ORDERLY,
        messageModel = MessageModel.CLUSTERING)
public class FenceEventConsumer implements RocketMQListener<String> {

    private static final Logger log = LoggerFactory.getLogger(FenceEventConsumer.class);

    private final ObjectMapper mapper;
    private final BroadcastService broadcast;
    private final MqttPublisher mqtt;

    public FenceEventConsumer(ObjectMapper mapper, BroadcastService broadcast, MqttPublisher mqtt) {
        this.mapper = mapper;
        this.broadcast = broadcast;
        this.mqtt = mqtt;
    }

    @Override
    public void onMessage(String payload) {
        FenceEvent event;
        try {
            event = mapper.readValue(payload, FenceEvent.class);
        } catch (JsonProcessingException e) {
            log.warn("dropping unparseable fence event: {} ({})", e.getOriginalMessage(), preview(payload));
            return;
        }
        try {
            broadcast.onFenceEvent(event);
            mqtt.publishFenceEvent(event);
        } catch (RuntimeException e) {
            log.error("failed to fan out fence event {} (fence={}), frame dropped: {}",
                    event.id(), event.fenceId(), e.getMessage(), e);
        }
    }

    private static String preview(String payload) {
        return payload != null && payload.length() > 300 ? payload.substring(0, 300) + "..." : payload;
    }
}
