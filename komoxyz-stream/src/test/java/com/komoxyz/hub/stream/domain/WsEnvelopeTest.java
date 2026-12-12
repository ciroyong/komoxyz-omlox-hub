package com.komoxyz.hub.stream.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.stream.support.TestJson;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 信封的线格式。
 *
 * <p>{@code payload} 恒为数组是 T06 的硬要求：单条消息发成对象时，客户端一律按数组解析，
 * 直接崩在第一帧。{@code List<Object>} 已经把它锁在类型上，这里再钉一次序列化结果，
 * 防止有人为了"省一层"改成 {@code Object}。
 */
class WsEnvelopeTest {

    private final ObjectMapper mapper = TestJson.mapper();

    private static Subscription sub(String topic) {
        return new Subscription(7L, "s1", topic, Map.of(), OffsetDateTime.parse("2026-12-11T10:00:00Z"));
    }

    private JsonNode toJson(WsEnvelope envelope) throws Exception {
        return mapper.readTree(mapper.writeValueAsString(envelope));
    }

    @Test
    @DisplayName("payload 恒为数组：单条消息序列化后是 [{...}]")
    void payloadIsAlwaysAnArray() throws Exception {
        WsEnvelope envelope = WsEnvelope.message(sub("locations"),
                List.of(Map.of("provider_id", "zz:stream:a")));

        JsonNode json = toJson(envelope);

        assertEquals("message", json.get("event").asText());
        assertEquals("locations", json.get("topic").asText());
        assertEquals(7L, json.get("subscription_id").asLong());
        assertTrue(json.get("payload").isArray(), "payload 必须是数组，不能退化成对象");
        assertEquals(1, json.get("payload").size());
        assertEquals("zz:stream:a", json.get("payload").get(0).get("provider_id").asText());
    }

    @Test
    @DisplayName("subscribed 帧带 topic 与 subscription_id，不带 payload")
    void subscribedCarriesIdAndTopic() throws Exception {
        JsonNode json = toJson(WsEnvelope.subscribed(sub("fence_events")));

        assertEquals("subscribed", json.get("event").asText());
        assertEquals("fence_events", json.get("topic").asText());
        assertEquals(7L, json.get("subscription_id").asLong());
        assertFalse(json.has("payload"));
        assertFalse(json.has("message"));
    }

    @Test
    @DisplayName("unsubscribed 帧只带 id：取消的键是 subscription_id，不是 topic")
    void unsubscribedCarriesIdOnly() throws Exception {
        JsonNode json = toJson(WsEnvelope.unsubscribed(42L));

        assertEquals("unsubscribed", json.get("event").asText());
        assertEquals(42L, json.get("subscription_id").asLong());
        assertFalse(json.has("topic"));
        assertFalse(json.has("payload"));
    }

    @Test
    @DisplayName("error 帧只有 message：命令级错误不带 topic/id")
    void errorCarriesMessageOnly() throws Exception {
        JsonNode json = toJson(WsEnvelope.error("unknown topic: nope"));

        assertEquals("error", json.get("event").asText());
        assertEquals("unknown topic: nope", json.get("message").asText());
        assertFalse(json.has("topic"));
        assertFalse(json.has("subscription_id"));
        assertFalse(json.has("payload"));
    }

    @Test
    @DisplayName("构造时复制 payload：调用方事后改列表不影响已投递的帧")
    void payloadIsCopiedAtConstruction() {
        List<Object> mutable = new ArrayList<>();
        mutable.add("first");

        WsEnvelope envelope = WsEnvelope.message(sub("locations"), mutable);
        mutable.add("second");

        assertEquals(1, envelope.payload().size());
        assertThrows(UnsupportedOperationException.class, () -> envelope.payload().add("third"),
                "已构造的信封不能再被改动");
    }
}
