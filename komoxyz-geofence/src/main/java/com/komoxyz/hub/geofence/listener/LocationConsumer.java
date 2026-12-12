package com.komoxyz.hub.geofence.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.geofence.service.GeofenceService;
import com.komoxyz.hub.geofence.support.GeofenceEventPublisher;
import com.komoxyz.hub.geofence.support.LocationMessage;

import org.apache.rocketmq.spring.annotation.ConsumeMode;
import org.apache.rocketmq.spring.annotation.MessageModel;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 顺序消费 {@code hub_location_normalized}。
 *
 * <p>{@code ORDERLY} 是硬要求：分区键是 {@code provider_id}，同一 provider 的位置必须
 * 严格按发送顺序进状态机，否则 ENTER/EXIT 会颠倒、容差计时器会被旧位置覆盖。
 *
 * <p>失败分两类处理，<b>不能一律吞掉或一律重抛</b>：
 * <ul>
 *   <li><b>反序列化失败</b> → 进死信并返回。重投同一个坏报文永远解析不出来，只会堵住
 *       这个 provider 的队列（顺序消费下一条都过不去），既发不出事件还让状态永远停在旧值。</li>
 *   <li><b>处理失败</b>（Redis/Mongo/MQ 抖动）→ <b>重抛</b>让 RocketMQ 重投。重投是安全的：
 *       状态机按 {@code lastTs} 幂等，重复位置不会产生第二个 ENTER。</li>
 * </ul>
 */
@Component
@RocketMQMessageListener(
        topic = "${komoxyz.geofence.location-topic}",
        consumerGroup = "${komoxyz.geofence.consumer-group}",
        consumeMode = ConsumeMode.ORDERLY,
        messageModel = MessageModel.CLUSTERING)
public class LocationConsumer implements RocketMQListener<String> {

    private static final Logger log = LoggerFactory.getLogger(LocationConsumer.class);

    private final ObjectMapper mapper;
    private final GeofenceService geofence;
    private final GeofenceEventPublisher publisher;

    public LocationConsumer(ObjectMapper mapper, GeofenceService geofence, GeofenceEventPublisher publisher) {
        this.mapper = mapper;
        this.geofence = geofence;
        this.publisher = publisher;
    }

    @Override
    public void onMessage(String payload) {
        LocationMessage message;
        try {
            message = mapper.readValue(payload, LocationMessage.class);
        } catch (JsonProcessingException e) {
            publisher.deadLetter("unparseable-location", payload, e.getOriginalMessage());
            return;
        }
        try {
            geofence.handle(message);
        } catch (RuntimeException e) {
            log.error("failed to process location for provider {}, will be redelivered: {}",
                    message.providerId(), e.getMessage(), e);
            throw e;
        }
    }
}
