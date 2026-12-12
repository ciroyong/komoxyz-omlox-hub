package com.komoxyz.hub.stream.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.stream.mqtt.MqttPublisher;
import com.komoxyz.hub.stream.service.BroadcastService;
import com.komoxyz.hub.stream.support.LocationMessage;

import org.apache.rocketmq.spring.annotation.ConsumeMode;
import org.apache.rocketmq.spring.annotation.MessageModel;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 消费 {@code hub_location_normalized}：广播给本实例的 WS 会话，同时投 MQTT。
 *
 * <p><b>consumer group 带实例 id</b>：RocketMQ 的同组消费者是集群消费（消息被分摊），
 * 那样只有部分实例能收到某条位置，而其它实例上的会话永远收不到。广播模式必须
 * "每实例一组、各收全量"，代价是每实例过全量流量（设计里已接受）。
 *
 * <p><b>CONCURRENTLY</b>：位置流是吞吐优先的，同一 provider 偶尔乱序只表现为客户端
 * 跳一下再回到正确位置（客户端按 {@code timestamp_generated} 覆盖）。事件流不一样，
 * 见 {@code FenceEventConsumer} 的 ORDERLY。
 *
 * <p><b>不让异常冒泡</b>：推送没有幂等键，重投会让客户端重复收到同一条位置，
 * 而"这一帧丢了"对实时展示只是少一个点。所以坏报文记 WARN 丢弃，处理异常记 ERROR 丢弃。
 */
@Component
@RocketMQMessageListener(
        topic = "${komoxyz.stream.location-topic}",
        consumerGroup = "${komoxyz.stream.consumer-group}-${komoxyz.stream.instance-id}-loc",
        consumeMode = ConsumeMode.CONCURRENTLY,
        messageModel = MessageModel.CLUSTERING)
public class LocationConsumer implements RocketMQListener<String> {

    private static final Logger log = LoggerFactory.getLogger(LocationConsumer.class);

    private final ObjectMapper mapper;
    private final BroadcastService broadcast;
    private final MqttPublisher mqtt;

    public LocationConsumer(ObjectMapper mapper, BroadcastService broadcast, MqttPublisher mqtt) {
        this.mapper = mapper;
        this.broadcast = broadcast;
        this.mqtt = mqtt;
    }

    @Override
    public void onMessage(String payload) {
        LocationMessage message;
        try {
            message = mapper.readValue(payload, LocationMessage.class);
        } catch (JsonProcessingException e) {
            log.warn("dropping unparseable location message: {} ({})",
                    e.getOriginalMessage(), preview(payload));
            return;
        }
        try {
            broadcast.onLocation(message);
            mqtt.publishLocation(message);
        } catch (RuntimeException e) {
            log.error("failed to fan out location for provider {}, frame dropped: {}",
                    message.providerId(), e.getMessage(), e);
        }
    }

    private static String preview(String payload) {
        return payload != null && payload.length() > 300 ? payload.substring(0, 300) + "..." : payload;
    }
}
