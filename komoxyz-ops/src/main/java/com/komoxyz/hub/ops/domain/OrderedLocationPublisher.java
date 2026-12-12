package com.komoxyz.hub.ops.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.ops.config.OpsProperties;

import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * 把适配器转换出的位置按 provider 顺序投递到 {@code hub_location_normalized}。
 *
 * <p><b>必须顺序发送</b>：geofence 的围栏状态机是有状态的，同一个 provider 的两条位置
 * 若被不同消费线程并行处理，会先看到 EXIT 再看到 ENTER，吐出错误的进出序列。
 * {@code syncSendOrderly(topic, payload, provider_id)} 把同一 provider 钉在同一条队列。
 *
 * <p><b>发字符串而不是 POJO</b>：{@code syncSendOrderly(topic, pojo, key)} 用的是
 * rocketmq-spring 自带的 ObjectMapper（camelCase），消费端按 snake_case 解析会全变 null。
 * 这里用全站 ObjectMapper 序列化成 JSON 字符串再发。
 *
 * <p>适配器的整体成功码是 204（规范要求逐条容错），所以这里重试后仍失败只记 ERROR、
 * 不向上抛：一条坏数据不应让整批 CMX 上报变成 5xx。失败会留在日志里供排查。
 */
@Component
public class OrderedLocationPublisher {

    private static final int MAX_ATTEMPTS = 3;
    private static final long BACKOFF_MILLIS = 20L;

    private static final Logger log = LoggerFactory.getLogger(OrderedLocationPublisher.class);

    private final RocketMQTemplate rocketMq;
    private final ObjectMapper mapper;
    private final OpsProperties properties;

    public OrderedLocationPublisher(RocketMQTemplate rocketMq, ObjectMapper mapper, OpsProperties properties) {
        this.rocketMq = rocketMq;
        this.mapper = mapper;
        this.properties = properties;
    }

    public boolean publish(NormalizedLocationMessage message) {
        String payload = serialize(message);
        RuntimeException last = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                rocketMq.syncSendOrderly(properties.locationTopic(), payload, message.providerId());
                return true;
            } catch (RuntimeException e) {
                last = e;
                log.warn("ordered send to {} failed (attempt {}/{}) for provider {}: {}",
                        properties.locationTopic(), attempt, MAX_ATTEMPTS, message.providerId(), e.getMessage());
                if (attempt < MAX_ATTEMPTS) {
                    sleepBackoff();
                }
            }
        }
        log.error("dropping location of provider {} after {} attempts: {}",
                message.providerId(), MAX_ATTEMPTS, last == null ? "unknown" : last.getMessage());
        return false;
    }

    private String serialize(NormalizedLocationMessage message) {
        try {
            return mapper.writeValueAsString(message);
        } catch (JsonProcessingException e) {
            // 序列化失败是自身 bug，但也不该让整批失败：退化为 toString 至少能进日志
            log.error("failed to serialize location of provider {}: {}", message.providerId(), e.getMessage());
            return String.valueOf(message);
        }
    }

    private static void sleepBackoff() {
        try {
            TimeUnit.MILLISECONDS.sleep(BACKOFF_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
