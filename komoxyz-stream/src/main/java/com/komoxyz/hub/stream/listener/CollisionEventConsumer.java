package com.komoxyz.hub.stream.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.model.event.CollisionEvent;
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
 * 消费 {@code hub_collision_event}。
 *
 * <p>ORDERLY，理由同 {@link FenceEventConsumer}：START / COLLIDING / END 的顺序是语义，
 * 乱序会让客户端停在"正在碰撞"的状态上。
 *
 * <p>{@code collisions} 必须是两个对象（规范明文）—— 这里不校验，校验在 geofence 的产生侧；
 * 推送层对不合规数据只记 WARN，<b>不做修补</b>：少一方的事件改不成对的，
 * 猜出来的第二方比缺字段更危险。
 */
@Component
@RocketMQMessageListener(
        topic = "${komoxyz.stream.collision-event-topic}",
        consumerGroup = "${komoxyz.stream.consumer-group}-${komoxyz.stream.instance-id}-coll",
        consumeMode = ConsumeMode.ORDERLY,
        messageModel = MessageModel.CLUSTERING)
public class CollisionEventConsumer implements RocketMQListener<String> {

    private static final Logger log = LoggerFactory.getLogger(CollisionEventConsumer.class);

    private final ObjectMapper mapper;
    private final BroadcastService broadcast;
    private final MqttPublisher mqtt;

    public CollisionEventConsumer(ObjectMapper mapper, BroadcastService broadcast, MqttPublisher mqtt) {
        this.mapper = mapper;
        this.broadcast = broadcast;
        this.mqtt = mqtt;
    }

    @Override
    public void onMessage(String payload) {
        CollisionEvent event;
        try {
            event = mapper.readValue(payload, CollisionEvent.class);
        } catch (JsonProcessingException e) {
            log.warn("dropping unparseable collision event: {} ({})", e.getOriginalMessage(), preview(payload));
            return;
        }
        try {
            broadcast.onCollisionEvent(event);
            mqtt.publishCollisionEvent(event);
        } catch (RuntimeException e) {
            log.error("failed to fan out collision event {}, frame dropped: {}", event.id(), e.getMessage(), e);
        }
    }

    private static String preview(String payload) {
        return payload != null && payload.length() > 300 ? payload.substring(0, 300) + "..." : payload;
    }
}
