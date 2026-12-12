package com.komoxyz.hub.stream.mqtt;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.crs.CrsWhitelist;
import com.komoxyz.hub.common.crs.DefaultCrsService;
import com.komoxyz.hub.common.enums.CollisionEventType;
import com.komoxyz.hub.common.enums.FenceEventType;
import com.komoxyz.hub.common.model.event.CollisionEvent;
import com.komoxyz.hub.common.model.event.FenceEvent;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.common.model.location.Collision;
import com.komoxyz.hub.stream.config.MqttProperties;
import com.komoxyz.hub.stream.domain.CrsProjector;
import com.komoxyz.hub.stream.domain.ZoneResolver;
import com.komoxyz.hub.stream.repository.ZoneSnapshotRepository;
import com.komoxyz.hub.stream.support.LocationMessage;
import com.komoxyz.hub.stream.support.TestJson;
import com.komoxyz.hub.stream.support.TestMessages;
import com.komoxyz.hub.stream.support.TopicNames;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * MQTT 发布的条数与主题。
 *
 * <p>这一层错了没有任何异常："少发一条"意味着某类订阅方永远收不到；"多发一条"
 * 意味着某类客户端收到别人的数据。两种都只能靠对主题与条数逐字断言。
 */
class MqttPublisherTest {

    private final ObjectMapper mapper = TestJson.mapper();
    private final List<Sent> sent = new ArrayList<>();
    private CrsProjector projector;
    private MqttPublisher publisher;

    @BeforeEach
    void setUp() {
        ZoneSnapshotRepository zones = mock(ZoneSnapshotRepository.class);
        when(zones.findById(anyString())).thenReturn(Optional.empty());
        when(zones.findByForeignId(anyString())).thenReturn(Optional.empty());
        projector = new CrsProjector(new DefaultCrsService(CrsWhitelist.defaults(), null),
                new ZoneResolver(zones), mapper);
        publisher = new MqttPublisher((topic, payload, qos) -> sent.add(new Sent(topic, payload, qos)),
                projector, mapper, new MqttProperties(true, "tcp://localhost:1883", "komoxyz-stream", 1, 64));
    }

    private List<Sent> withPrefix(String prefix) {
        return sent.stream().filter(item -> item.topic().startsWith(prefix)).toList();
    }

    private JsonNode payloadOf(Sent item) throws Exception {
        return mapper.readTree(item.payload());
    }

    @Test
    @DisplayName("一次位置更新产生 2 条 location_updates：local 与 epsg4326 各一条")
    void locationIsPublishedTwice() throws Exception {
        publisher.publishLocation(TestMessages.withLocal());

        List<Sent> updates = withPrefix(TopicNames.MQTT_ROOT + "/location_updates/");
        assertEquals(2, updates.size(), "同一位置必须按两个投影各发一条");

        Sent local = updates.get(0);
        assertEquals("omlox/json/location_updates/local/" + TestMessages.PROVIDER, local.topic());
        assertEquals("local", payloadOf(local).get("crs").asText());
        // local 用上报时的原始坐标，不是 wgs84 反算
        assertArrayEquals(new double[]{100.0, 200.0},
                mapper.treeToValue(payloadOf(local).get("position").get("coordinates"), double[].class), 1e-9);

        Sent wgs84 = updates.get(1);
        assertEquals("omlox/json/location_updates/epsg4326/" + TestMessages.PROVIDER, wgs84.topic());
        assertEquals(CrsWhitelist.WGS84, payloadOf(wgs84).get("crs").asText());
        assertArrayEquals(new double[]{12.0005, 51.0005},
                mapper.treeToValue(payloadOf(wgs84).get("position").get("coordinates"), double[].class), 1e-9);
    }

    @Test
    @DisplayName("local 投影失败：只发 epsg4326 一条，不用 wgs84 冒充 local")
    void localFailurePublishesOnlyWgs84() {
        publisher.publishLocation(TestMessages.withoutLocal());

        List<Sent> updates = withPrefix(TopicNames.MQTT_ROOT + "/location_updates/");
        assertEquals(1, updates.size());
        assertEquals("omlox/json/location_updates/epsg4326/" + TestMessages.PROVIDER, updates.get(0).topic());
    }

    @Test
    @DisplayName("motion 也发两档：trackable_motions/{local|epsg4326}/{trackable_id}")
    void motionIsPublishedTwice() {
        publisher.publishLocation(TestMessages.withLocal());

        List<Sent> motions = withPrefix(TopicNames.MQTT_ROOT + "/trackable_motions/");
        assertEquals(2, motions.size());
        assertEquals("omlox/json/trackable_motions/local/" + TestMessages.TRACKABLE, motions.get(0).topic());
        assertEquals("omlox/json/trackable_motions/epsg4326/" + TestMessages.TRACKABLE, motions.get(1).topic());
    }

    @Test
    @DisplayName("没有 trackable_id 就不发 motion：不用随机 id 造一条没人能订的消息")
    void noTrackableMeansNoMotion() {
        publisher.publishLocation(TestMessages.withoutLocal());

        assertTrue(withPrefix(TopicNames.MQTT_ROOT + "/trackable_motions/").isEmpty());
    }

    @Test
    @DisplayName("围栏事件发三处：围栏、trackable、provider，payload 完全相同")
    void fenceEventIsPublishedThreeTimes() {
        publisher.publishFenceEvent(fenceEvent());

        assertEquals(3, sent.size());
        String fenceId = "6c6c6c6c-0000-0000-0000-000000000005";
        assertEquals("omlox/json/fence_events/" + fenceId, sent.get(0).topic());
        assertEquals("omlox/json/fence_events/trackables/" + TestMessages.TRACKABLE, sent.get(1).topic());
        assertEquals("omlox/json/fence_events/providers/" + TestMessages.PROVIDER, sent.get(2).topic());

        String payload = sent.get(0).payload();
        assertTrue(sent.stream().allMatch(item -> payload.equals(item.payload())), "三处必须是同一份事件体");
        assertTrue(sent.stream().allMatch(item -> item.qos() == 1));
    }

    @Test
    @DisplayName("碰撞事件按涉及的每一方各发一条（双方都订得上）")
    void collisionEventIsPublishedPerSide() throws Exception {
        publisher.publishCollisionEvent(collisionEvent());

        assertEquals(2, sent.size());
        assertEquals("omlox/json/collision_events/epsg4326/" + TestMessages.TRACKABLE, sent.get(0).topic());
        assertEquals("omlox/json/collision_events/epsg4326/6c6c6c6c-0000-0000-0000-0000000000a2",
                sent.get(1).topic());
        assertEquals(sent.get(0).payload(), sent.get(1).payload());
        assertEquals(CollisionEventType.COLLISION_START.wire(),
                payloadOf(sent.get(0)).get("collision_type").asText());
    }

    @Test
    @DisplayName("接近型上报走 proximity_updates/{zone_id}/{provider_id}，不带坐标")
    void proximityIsPublishedWithoutProjection() throws Exception {
        publisher.publishLocation(proximityMessage());

        List<Sent> proximity = withPrefix(TopicNames.MQTT_ROOT + "/proximity_updates/");
        assertEquals(1, proximity.size());
        assertEquals("omlox/json/proximity_updates/" + TestMessages.ZONE_ID + "/" + TestMessages.PROVIDER,
                proximity.get(0).topic());
        JsonNode payload = payloadOf(proximity.get(0));
        assertEquals("rfid", payload.get("provider_type").asText());
        assertTrue(payload.get("position") == null, "Proximity 本来就不带坐标");
    }

    @Test
    @DisplayName("没有 provider_id 的消息直接跳过：主题最后一段会是空串")
    void blankProviderIsSkipped() {
        publisher.publishLocation(new LocationMessage(" ", "uwb", TestMessages.SOURCE, TestMessages.ZONE_ID,
                null, new double[]{12.0, 51.0}, null, "EPSG:4326", TestMessages.TS, TestMessages.TS,
                0.5, 1, null, null, null, null, "LOCATION"));

        assertTrue(sent.isEmpty());
    }

    @Test
    @DisplayName("MQTT 关闭（transport=null）：发布静默挂起，不影响 WS 通道")
    void disabledTransportSwallowsPublishes() {
        MqttPublisher disabled = new MqttPublisher(null, projector, mapper,
                new MqttProperties(false, "tcp://localhost:1883", "komoxyz-stream", 1, 64));

        disabled.publishLocation(TestMessages.withLocal());
        disabled.publishFenceEvent(fenceEvent());
        disabled.publishCollisionEvent(collisionEvent());

        assertTrue(sent.isEmpty());
    }

    private static FenceEvent fenceEvent() {
        return new FenceEvent(UUID.randomUUID(),
                UUID.fromString("6c6c6c6c-0000-0000-0000-000000000005"),
                FenceEventType.REGION_ENTRY, TestMessages.PROVIDER, TestMessages.trackableId(),
                List.of(TestMessages.trackableId()), "foreign-1",
                OffsetDateTime.parse("2026-12-11T10:00:00Z"), null, Map.of());
    }

    private static CollisionEvent collisionEvent() {
        Collision first = new Collision(TestMessages.TRACKABLE, "trackable", Point.of(12.0, 51.0), null, 2);
        Collision second = new Collision("6c6c6c6c-0000-0000-0000-0000000000a2", "trackable",
                Point.of(12.0001, 51.0), null, 2);
        return new CollisionEvent(UUID.randomUUID(), CollisionEventType.COLLISION_START,
                OffsetDateTime.parse("2026-12-11T10:00:00Z"), null,
                OffsetDateTime.parse("2026-12-11T10:00:00Z"), List.of(first, second), null, 0.4);
    }

    private static LocationMessage proximityMessage() {
        return new LocationMessage(TestMessages.PROVIDER, "rfid", TestMessages.SOURCE, TestMessages.ZONE_ID,
                null, new double[]{12.0005, 51.0005}, null, "EPSG:4326",
                TestMessages.TS, TestMessages.TS, 3.0, 1, null, null, null, null, "PROXIMITY");
    }

    private record Sent(String topic, String payload, int qos) {
    }
}
