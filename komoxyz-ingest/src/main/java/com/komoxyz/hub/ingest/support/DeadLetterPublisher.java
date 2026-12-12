package com.komoxyz.hub.ingest.support;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 死信投递：处理不了的原始报文原样进 {@code hub_dlq}。
 *
 * <p>为什么<b>不解析</b> payload：能进死信就说明它已经解析失败过一次，
 * 再解析一遍只会再抛一次。DLQ 的用途是"留证 + 事后重放"，
 * 所以信封里只有原因、时间和原始字符串。
 *
 * <p><b>MQ 发不出去时溢出到 Redis</b>（{@code hub:dlq:overflow}）：
 * broker 重启 / 网络分区时 {@code syncSend} 必失败，只记日志等于丢数据 ——
 * 尤其在这条路径上，进 DLQ 的报文本来就已经是最后一站。
 * Redis 与 MQ 同时不可用才会真的只剩日志。
 */
@Component
public class DeadLetterPublisher {

    private static final Logger log = LoggerFactory.getLogger(DeadLetterPublisher.class);

    /** 溢出列表：运维用 {@code LRANGE hub:dlq:overflow 0 -1} 取出重放。 */
    private static final String OVERFLOW_KEY = "hub:dlq:overflow";

    /** 上限 9999：超出时保留最新的，丢最旧的（新失败更值得查）。 */
    private static final long OVERFLOW_MAX = 9999;

    private final RocketMQTemplate rocketMq;
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;

    public DeadLetterPublisher(RocketMQTemplate rocketMq, StringRedisTemplate redis, ObjectMapper mapper) {
        this.rocketMq = rocketMq;
        this.redis = redis;
        this.mapper = mapper;
    }

    /**
     * @param reason  机器可读的短原因（会进指标标签，不要拼 userId / 时间戳）
     * @param payload 原始报文，一个字节都不改写
     * @param detail  人读的补充信息，可为 null
     */
    public void publish(String reason, String payload, String detail) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("reason", reason);
        envelope.put("detail", detail);
        envelope.put("occurredAt", OffsetDateTime.now().toString());
        envelope.put("payload", payload);
        try {
            rocketMq.syncSend(IngestTopics.DLQ, envelope);
        } catch (RuntimeException e) {
            spill(envelope, reason, e);
        }
    }

    /**
     * 把信封落到 Redis 列表，避免"记录失败"变成"数据消失"。
     *
     * <p>LEFT PUSH + TRIM 保留最新条目：溢出时丢最旧的，因为新失败更可能还在排障窗口内。
     */
    private void spill(Map<String, Object> envelope, String reason, RuntimeException cause) {
        try {
            String json = mapper.writeValueAsString(envelope);
            redis.opsForList().leftPush(OVERFLOW_KEY, json);
            redis.opsForList().trim(OVERFLOW_KEY, 0, OVERFLOW_MAX);
            log.error("failed to publish to {} (reason={}), spilled to {}: {}",
                    IngestTopics.DLQ, reason, OVERFLOW_KEY, cause.getMessage());
        } catch (JsonProcessingException | RuntimeException spillFailure) {
            // 两处都失败：至少把原文留在日志里，它还能被人工恢复
            log.error("DLQ and Redis spill both failed, payload dropped: {}", envelope.get("payload"), spillFailure);
        }
    }
}
