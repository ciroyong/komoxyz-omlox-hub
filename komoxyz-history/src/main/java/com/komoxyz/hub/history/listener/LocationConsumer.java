package com.komoxyz.hub.history.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.history.domain.BatchBuffer;
import com.komoxyz.hub.history.domain.LocationRecord;
import com.komoxyz.hub.history.support.LocationMessageView;
import com.komoxyz.hub.history.support.LocationRecordFactory;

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
 * 消费 {@code hub_location_normalized}，转成记录塞进攒批队列。
 *
 * <p>消费模式用 {@code CONCURRENTLY}，与 geofence 的 {@code ORDERLY} 不同：
 * 历史表只追加，查询按 {@code ts} 排序，写入顺序不影响结果；而顺序消费会把
 * 单队列吞吐压到一条线程上，5 万点/秒直接堆在 broker。
 *
 * <p>失败处理：
 * <ul>
 *   <li><b>反序列化失败</b> → ERROR 后返回（坏报文重投一万次也解析不出来）</li>
 *   <li><b>队列满</b> → {@code offer} 内部阻塞（反压到 RocketMQ），不是丢弃</li>
 *   <li><b>落库失败</b> → 不在消费线程发生：{@code BatchBuffer} 重试 3 次后 ERROR 丢弃</li>
 * </ul>
 */
@Component
@RocketMQMessageListener(
        topic = "${komoxyz.history.location-topic}",
        consumerGroup = "${komoxyz.history.consumer-group}",
        consumeMode = ConsumeMode.CONCURRENTLY,
        messageModel = MessageModel.CLUSTERING)
public class LocationConsumer implements RocketMQListener<String> {

    private static final Logger log = LoggerFactory.getLogger(LocationConsumer.class);

    private final ObjectMapper mapper;
    private final LocationRecordFactory factory;
    private final BatchBuffer<LocationRecord> buffer;

    public LocationConsumer(ObjectMapper mapper,
                            LocationRecordFactory factory,
                            BatchBuffer<LocationRecord> locationBatchBuffer) {
        this.mapper = mapper;
        this.factory = factory;
        this.buffer = locationBatchBuffer;
    }

    @Override
    public void onMessage(String payload) {
        LocationMessageView message;
        try {
            message = mapper.readValue(payload, LocationMessageView.class);
        } catch (JsonProcessingException e) {
            log.error("unparseable location message dropped: {}", e.getOriginalMessage());
            return;
        }
        if (message.providerId() == null || message.source() == null) {
            log.error("location message missing provider_id/source dropped: {}", payload);
            return;
        }
        LocationRecord record = factory.from(message, OffsetDateTime.now(ZoneOffset.UTC));
        if (!buffer.offer(record)) {
            // 只会在优雅停机期间发生：队列已关闭，消息留给 RocketMQ 重投
            log.warn("location buffer is closed, message will be redelivered: provider={}", message.providerId());
        }
    }
}
