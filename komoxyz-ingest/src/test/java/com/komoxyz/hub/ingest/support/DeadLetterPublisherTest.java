package com.komoxyz.hub.ingest.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 死信溢出分支的契约测试（不起 Spring 上下文、不连 broker / Redis）。
 *
 * <p>这里只锁两件事：broker 挂掉时信封进了 Redis 列表，以及<b>两处都失败时不抛</b>。
 * 第二条是安全网：DLQ 路径本来就在异常处理里，再抛一次会把原始报文的处理彻底打断。
 */
class DeadLetterPublisherTest {

    private static final String OVERFLOW_KEY = "hub:dlq:overflow";

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private RocketMQTemplate rocketMq;
    private StringRedisTemplate redis;
    private ListOperations<String, String> list;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        rocketMq = mock(RocketMQTemplate.class);
        redis = mock(StringRedisTemplate.class);
        list = mock(ListOperations.class);
    }

    @Test
    @DisplayName("broker 发不出去 → 溢出到 hub:dlq:overflow，LEFT PUSH + TRIM 9999")
    void spillsToRedisWhenBrokerIsDown() throws Exception {
        when(rocketMq.syncSend(anyString(), (Object) any())).thenThrow(new RuntimeException("broker down"));
        when(redis.opsForList()).thenReturn(list);

        new DeadLetterPublisher(rocketMq, redis, mapper).publish("unparseable", "{\"bad\":", "json parse failed");

        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(list).leftPush(eq(OVERFLOW_KEY), json.capture());
        verify(list).trim(OVERFLOW_KEY, 0, 9999);

        JsonNode envelope = mapper.readTree(json.getValue());
        assertEquals("unparseable", envelope.get("reason").asText());
        // payload 必须原样：进死信说明它已经解析失败过，再改写就无法重放
        assertEquals("{\"bad\":", envelope.get("payload").asText());
        assertEquals("json parse failed", envelope.get("detail").asText());
    }

    @Test
    @DisplayName("broker 正常时不留 Redis 副本（避免重复重放）")
    void doesNotSpillWhenPublishSucceeds() {
        new DeadLetterPublisher(rocketMq, redis, mapper).publish("unparseable", "{}", null);

        verifyNoInteractions(redis);
    }

    @Test
    @DisplayName("MQ 与 Redis 同时失败 → 只记日志，不向上抛")
    void swallowsDoubleFailure() {
        when(rocketMq.syncSend(anyString(), (Object) any())).thenThrow(new RuntimeException("broker down"));
        when(redis.opsForList()).thenThrow(new RuntimeException("redis down"));

        DeadLetterPublisher publisher = new DeadLetterPublisher(rocketMq, redis, mapper);

        assertDoesNotThrow(() -> publisher.publish("unparseable", "{}", null));
    }
}
