package com.komoxyz.hub.stream.support;

/**
 * 两条出站通道的"名字"。
 *
 * <p><b>为什么全部集中在这里</b>：WS 的 topic 是四个固定串，MQTT 的是十棵子树，
 * 两边还共用 {@code provider_id} / {@code trackable_id} 这些标识。散在消费者里拼字符串，
 * 改一个层级就会漏改一处，而客户端只能表现为"收不到"——没有任何报错。
 *
 * <p>MQTT 主题树里 <b>id 在路径里，路径即过滤</b>：订阅方关心谁就订谁的子树，
 * 服务端不做字段级筛选。这也是 WS 与 MQTT 最本质的差别（WS 有订阅表和 8 项过滤）。
 *
 * <p>{@code provider_id} 常见是 MAC（{@code aa:bb:cc:dd:ee:ff}），冒号在 MQTT 主题里合法，
 * 只有 {@code / + #} 三个字符是特殊字符。
 */
public final class TopicNames {

    /** MQTT 主题树根，与 omlox 规范一致。 */
    public static final String MQTT_ROOT = "omlox/json";

    /** WS 支持的 topic：未知值必须回 error 而不是断链。 */
    public static final String WS_LOCATIONS = "locations";
    public static final String WS_TRACKABLE_MOTIONS = "trackable_motions";
    public static final String WS_FENCE_EVENTS = "fence_events";
    public static final String WS_COLLISION_EVENTS = "collision_events";

    /** MQTT 只有两个投影，不像 WS 支持任意 CRS。 */
    public static final String MQTT_CRS_LOCAL = "local";
    public static final String MQTT_CRS_EPSG4326 = "epsg4326";

    private TopicNames() {
    }

    public static boolean isWsTopic(String topic) {
        return WS_LOCATIONS.equals(topic)
                || WS_TRACKABLE_MOTIONS.equals(topic)
                || WS_FENCE_EVENTS.equals(topic)
                || WS_COLLISION_EVENTS.equals(topic);
    }

    /** {@code omlox/json/location_updates/{local|epsg4326}/{provider_id}} */
    public static String locationUpdates(String crsSegment, String providerId) {
        return MQTT_ROOT + "/location_updates/" + crsSegment + "/" + providerId;
    }

    /** {@code omlox/json/trackable_motions/{local|epsg4326}/{trackable_id}} */
    public static String trackableMotions(String crsSegment, String trackableId) {
        return MQTT_ROOT + "/trackable_motions/" + crsSegment + "/" + trackableId;
    }

    /** {@code omlox/json/fence_events/{fence_id}} */
    public static String fenceEvent(String fenceId) {
        return MQTT_ROOT + "/fence_events/" + fenceId;
    }

    /** {@code omlox/json/fence_events/trackables/{trackable_id}} */
    public static String fenceEventForTrackable(String trackableId) {
        return MQTT_ROOT + "/fence_events/trackables/" + trackableId;
    }

    /** {@code omlox/json/fence_events/providers/{provider_id}} */
    public static String fenceEventForProvider(String providerId) {
        return MQTT_ROOT + "/fence_events/providers/" + providerId;
    }

    /** {@code omlox/json/collision_events/epsg4326/{trackable_id}} */
    public static String collisionEvent(String trackableId) {
        return MQTT_ROOT + "/collision_events/" + MQTT_CRS_EPSG4326 + "/" + trackableId;
    }

    /** {@code omlox/json/proximity_updates/{zone_id}/{provider_id}} */
    public static String proximityUpdate(String zoneId, String providerId) {
        return MQTT_ROOT + "/proximity_updates/" + zoneId + "/" + providerId;
    }
}
