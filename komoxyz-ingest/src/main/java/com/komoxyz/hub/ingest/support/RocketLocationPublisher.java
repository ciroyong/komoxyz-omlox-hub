package com.komoxyz.hub.ingest.support;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.error.HubError;
import com.komoxyz.hub.common.error.HubException;

import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * 位置消息的顺序发送实现。
 *
 * <p><b>只能用 {@code syncSendOrderly}</b>：{@code syncSend} 走的是普通消息，
 * broker 端会轮询/随机分配到不同队列，同一 provider 的相邻两条位置可能被
 * 不同消费者并行处理。geofence 的围栏状态机是有状态的（当前在围栏内/外），
 * 乱序会让它先看到 EXIT 再看到 ENTER，吐出错误的进出序列。
 *
 * <p>重试 3 次仍失败 → 写 {@code hub_dlq} 并抛 503，让 HTTP 上报方重传。
 * <b>不能吞掉失败返回 204</b>：那样调用方会以为数据已入库，位置从此静默丢失。
 *
 * <p><b>发的是自己用 Spring mapper 序列化好的 JSON 字符串，而不是 POJO</b>：
 * {@code syncSendOrderly(topic, pojo, key)} 会用 rocketmq-spring 自带的 ObjectMapper，
 * 它是默认 camelCase 且不认 common 的命名策略 —— 下游按 snake_case 解析会全军 null。
 */
@Component
public class RocketLocationPublisher implements com.komoxyz.hub.ingest.domain.LocationPublisher {

    private static final int MAX_ATTEMPTS = 3;
    private static final long BACKOFF_MILLIS = 20L;

    private static final Logger log = LoggerFactory.getLogger(RocketLocationPublisher.class);

    private final RocketMQTemplate rocketMq;
    private final DeadLetterPublisher deadLetters;
    private final ObjectMapper mapper;

    public RocketLocationPublisher(RocketMQTemplate rocketMq, DeadLetterPublisher deadLetters, ObjectMapper mapper) {
        this.rocketMq = rocketMq;
        this.deadLetters = deadLetters;
        this.mapper = mapper;
    }

    @Override
    public void publish(NormalizedLocationMessage message, String hashKey) {
        String payload = serialize(message);
        RuntimeException last = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                rocketMq.syncSendOrderly(IngestTopics.LOCATION_NORMALIZED, payload, hashKey);
                return;
            } catch (RuntimeException e) {
                last = e;
                log.warn("ordered send to {} failed (attempt {}/{}) for provider {}: {}",
                        IngestTopics.LOCATION_NORMALIZED, attempt, MAX_ATTEMPTS, hashKey, e.getMessage());
                if (attempt < MAX_ATTEMPTS) {
                    sleepBackoff();
                }
            }
        }
        deadLetters.publish("location-publish-failed", payload,
                last == null ? null : last.getClass().getSimpleName() + ": " + last.getMessage());
        throw new HubException(HubError.of(503,
                "location delivery failed for provider " + message.providerId() + ", retry later"));
    }

    private String serialize(NormalizedLocationMessage message) {
        try {
            return mapper.writeValueAsString(message);
        } catch (JsonProcessingException e) {
            // 序列化不了也要能留证：退回 toString，DLQ 里至少能看出是哪个 provider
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
