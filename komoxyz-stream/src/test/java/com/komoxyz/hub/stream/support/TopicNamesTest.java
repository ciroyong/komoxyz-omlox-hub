package com.komoxyz.hub.stream.support;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MQTT 主题逐字对照 T06 §8.1。
 *
 * <p>这些字符串是客户端<b>订阅</b>的键：多一个层级、crs 段写成 {@code EPSG:4326}，
 * 服务端照发、客户端收不到，两端都没有异常。只能靠逐字断言。
 */
class TopicNamesTest {

    @Test
    @DisplayName("位置双投影：location_updates/{local|epsg4326}/{provider_id}")
    void locationUpdates() {
        assertEquals("omlox/json/location_updates/local/zz:stream:a",
                TopicNames.locationUpdates(TopicNames.MQTT_CRS_LOCAL, "zz:stream:a"));
        assertEquals("omlox/json/location_updates/epsg4326/zz:stream:a",
                TopicNames.locationUpdates(TopicNames.MQTT_CRS_EPSG4326, "zz:stream:a"));
    }

    @Test
    @DisplayName("motion 双投影：trackable_motions/{local|epsg4326}/{trackable_id}")
    void trackableMotions() {
        assertEquals("omlox/json/trackable_motions/local/6c6c6c6c-0000-0000-0000-0000000000a1",
                TopicNames.trackableMotions(TopicNames.MQTT_CRS_LOCAL, TestMessages.TRACKABLE));
        assertEquals("omlox/json/trackable_motions/epsg4326/6c6c6c6c-0000-0000-0000-0000000000a1",
                TopicNames.trackableMotions(TopicNames.MQTT_CRS_EPSG4326, TestMessages.TRACKABLE));
    }

    @Test
    @DisplayName("围栏事件三处：fence_id、trackables/{id}、providers/{id}")
    void fenceEvents() {
        String fenceId = "6c6c6c6c-0000-0000-0000-000000000005";
        assertEquals("omlox/json/fence_events/" + fenceId, TopicNames.fenceEvent(fenceId));
        assertEquals("omlox/json/fence_events/trackables/" + TestMessages.TRACKABLE,
                TopicNames.fenceEventForTrackable(TestMessages.TRACKABLE));
        assertEquals("omlox/json/fence_events/providers/zz:stream:a",
                TopicNames.fenceEventForProvider("zz:stream:a"));
    }

    @Test
    @DisplayName("碰撞事件只有 epsg4326 一档：collision_events/epsg4326/{trackable_id}")
    void collisionEvents() {
        assertEquals("omlox/json/collision_events/epsg4326/" + TestMessages.TRACKABLE,
                TopicNames.collisionEvent(TestMessages.TRACKABLE));
    }

    @Test
    @DisplayName("proximity：proximity_updates/{zone_id}/{provider_id}")
    void proximityUpdates() {
        assertEquals("omlox/json/proximity_updates/" + TestMessages.ZONE_ID + "/zz:stream:a",
                TopicNames.proximityUpdate(TestMessages.ZONE_ID, "zz:stream:a"));
    }

    @Test
    @DisplayName("WS 只认四个 topic：拼错必须判未知，不能宽容放过")
    void wsTopicsAreClosedSet() {
        assertTrue(TopicNames.isWsTopic("locations"));
        assertTrue(TopicNames.isWsTopic("trackable_motions"));
        assertTrue(TopicNames.isWsTopic("fence_events"));
        assertTrue(TopicNames.isWsTopic("collision_events"));

        assertFalse(TopicNames.isWsTopic("location"));
        assertFalse(TopicNames.isWsTopic("Locations"));
        assertFalse(TopicNames.isWsTopic(null));
    }
}
