package com.komoxyz.hub.geofence.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 入站消息的解析。
 *
 * <p>两个必须钉住的点：
 * <ul>
 *   <li>snake_case 与 camelCase 都能读（生产者历史上混用过两种 mapper）；</li>
 *   <li>二维位置取 {@code altitude()} 必须返回 {@code null} 而不是抛 NPE
 *       —— 曾经因为三元表达式的数值提升把 null 拆箱，所有二维位置全部消费失败并无限重投。</li>
 * </ul>
 */
class LocationMessageTest {

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    @DisplayName("snake_case 报文：字段全部读出")
    void readsSnakeCase() throws Exception {
        String payload = """
                {
                  "provider_id": "aa:bb:cc:dd:ee:01",
                  "provider_type": "uwb",
                  "zone_id": "11111111-1111-1111-1111-111111111111",
                  "wgs84": [12.0005, 51.0005],
                  "timestamp_generated": "2026-12-11T10:00:00Z",
                  "floor": 2
                }
                """;

        LocationMessage message = mapper.readValue(payload, LocationMessage.class);

        assertEquals("aa:bb:cc:dd:ee:01", message.providerId());
        assertEquals("uwb", message.providerType());
        assertTrue(message.hasWgs84());
        assertFalse(message.hasLocal());
        assertEquals(2, message.floor());
        assertEquals(12.0005, message.wgs84()[0], 1e-9);
        assertEquals(0L, message.timestampGenerated().toInstant().getEpochSecond() % 60);
    }

    @Test
    @DisplayName("camelCase 报文（生产者用了默认 mapper）：靠 alias 也能读出")
    void readsCamelCase() throws Exception {
        String payload = """
                {"providerId": "aa:bb:cc:dd:ee:02", "wgs84": [12.0, 51.0], "timestampGenerated": "2026-12-11T10:00:00Z"}
                """;

        LocationMessage message = mapper.readValue(payload, LocationMessage.class);

        assertEquals("aa:bb:cc:dd:ee:02", message.providerId());
        assertEquals("2026-12-11T10:00:00Z", message.timestampGenerated().toInstant().toString());
    }

    @Test
    @DisplayName("二维位置：altitude() 返回 null，不抛 NPE")
    void altitudeIsNullFor2d() throws Exception {
        LocationMessage message = mapper.readValue(
                "{\"provider_id\":\"p\",\"wgs84\":[12.0,51.0]}", LocationMessage.class);

        assertNull(message.altitude());
    }

    @Test
    @DisplayName("local 三维位置：altitude() 取 local[2]")
    void altitudeFromLocal() throws Exception {
        LocationMessage message = mapper.readValue(
                "{\"provider_id\":\"p\",\"local\":[1.0,2.0,3.5]}", LocationMessage.class);

        assertEquals(3.5, message.altitude(), 1e-9);
        assertTrue(message.hasLocal());
    }

    @Test
    @DisplayName("wgs84 三维位置：altitude() 取 wgs84[2]")
    void altitudeFromWgs84() throws Exception {
        LocationMessage message = mapper.readValue(
                "{\"provider_id\":\"p\",\"wgs84\":[12.0,51.0,4.25]}", LocationMessage.class);

        assertEquals(4.25, message.altitude(), 1e-9);
    }
}
