package com.komoxyz.hub.ingest.support;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 广播/位置消息的线上形状。
 *
 * <p>entity 用 {@code RocketMQTemplate} 发 POJO，序列化是 rocketmq-spring 自带的
 * <b>camelCase</b> mapper；而 common 的 mapper 是 snake_case。这里把这两个容易
 * "静默变 null"的差异钉死在测试里。
 */
class EntityChangedEventTest {

    /** 与 common 的 Jackson 约定一致：snake_case、null 不输出、未知字段不报错。 */
    private final ObjectMapper mapper = Jackson2ObjectMapperBuilder.json()
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .serializationInclusion(JsonInclude.Include.NON_NULL)
            .featuresToDisable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    @Test
    @DisplayName("camelCase（rocketmq-spring 的默认序列化）能解析出 entityType")
    void parsesCamelCasePayload() throws Exception {
        EntityChangedEvent event = mapper.readValue("""
                {"entityType":"zone","id":"z-1","version":3,"op":"update",
                 "occurredAt":"2026-12-11T10:00:00Z"}
                """, EntityChangedEvent.class);

        assertEquals("zone", event.entityType());
        assertEquals("z-1", event.id());
        assertEquals("update", event.op());
        assertNotNull(event.occurredAt());
        assertFalse(event.clearsAll());
    }

    @Test
    @DisplayName("snake_case（common mapper 自己发）同样能解析")
    void parsesSnakeCasePayload() throws Exception {
        EntityChangedEvent event = mapper.readValue("""
                {"entity_type":"provider","id":"*","op":"delete"}
                """, EntityChangedEvent.class);

        assertEquals("provider", event.entityType());
        assertTrue(event.clearsAll());
        assertNull(event.occurredAt());
    }

    @Test
    @DisplayName("位置消息出站用 common mapper → snake_case，下游解析不会全 null")
    void normalizedMessageUsesSnakeCaseOnTheWire() throws Exception {
        NormalizedLocationMessage message = new NormalizedLocationMessage(
                "aa:bb:cc:dd:ee:01", "uwb", "site-a", "z-1", null,
                new double[]{8.0, 50.0}, null, "local", null, null, 1.5, null, null, null,
                null, null, "LOCATION");

        String json = mapper.writeValueAsString(message);

        assertTrue(json.contains("\"provider_id\":\"aa:bb:cc:dd:ee:01\""), json);
        assertTrue(json.contains("\"zone_id\":\"z-1\""), json);
        assertFalse(json.contains("providerId"), json);
    }
}
