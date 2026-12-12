package com.komoxyz.hub.stream.mqtt;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.crs.CrsWhitelist;
import com.komoxyz.hub.common.enums.ProximityProviderType;
import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.event.CollisionEvent;
import com.komoxyz.hub.common.model.event.FenceEvent;
import com.komoxyz.hub.common.model.location.Collision;
import com.komoxyz.hub.common.model.location.Location;
import com.komoxyz.hub.common.model.location.Proximity;
import com.komoxyz.hub.common.model.location.TrackableMotion;
import com.komoxyz.hub.stream.config.MqttProperties;
import com.komoxyz.hub.stream.domain.CrsProjector;
import com.komoxyz.hub.stream.domain.ProjectionUnavailableException;
import com.komoxyz.hub.stream.support.LocationMessage;
import com.komoxyz.hub.stream.support.TopicNames;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * MQTT 发布：拼主题 + 序列化 + 交给 transport。
 *
 * <p>与 WS 的三处本质差别，必须体现在代码里：
 * <table>
 *   <tr><th></th><th>WS</th><th>MQTT</th></tr>
 *   <tr><td>投影</td><td>任意 CRS（订阅级）</td><td>只有 {@code local} 与 {@code epsg4326}</td></tr>
 *   <tr><td>过滤</td><td>服务端 8 项</td><td>无 —— 路径即过滤</td></tr>
 *   <tr><td>订阅</td><td>有 {@code subscription_id}</td><td>无，broker 侧订阅</td></tr>
 * </table>
 *
 * <p><b>一次位置更新发两条</b>（{@code local} + {@code epsg4326}），除非 local 投影失败
 * （{@code source} 未标定且上报本身不是 local）：那时只发 epsg4326。
 * 用 wgs84 的值冒充 local 是这层最严重的错误 —— 客户端会把点画到赤道附近。
 *
 * <p>流是<b>唯一</b>的 MQTT client：业务代码不许自己连 EMQX，broker 才能随时替换。
 */
public class MqttPublisher {

    private static final Logger log = LoggerFactory.getLogger(MqttPublisher.class);

    private final MqttTransport transport;
    private final CrsProjector projector;
    private final ObjectMapper mapper;
    private final int qos;

    /**
     * @param transport {@code null} 表示 MQTT 通道被关掉（{@code komoxyz.mqtt.enabled=false}）：
     *                  所有 publish 直接返回，不造空实现去假装发过
     */
    public MqttPublisher(MqttTransport transport, CrsProjector projector, ObjectMapper mapper,
                         MqttProperties properties) {
        this.transport = transport;
        this.projector = projector;
        this.mapper = mapper;
        this.qos = properties.qos();
        if (transport == null) {
            log.info("mqtt outbound disabled (komoxyz.mqtt.enabled=false): websocket channel only");
        }
    }

    /** 一条归一化位置：location_updates 两条 + trackable_motions 两条 + 可选的 proximity。 */
    public void publishLocation(LocationMessage message) {
        if (message.providerId() == null || message.providerId().isBlank()) {
            return;
        }
        Location base;
        try {
            base = projector.baseLocation(message);
        } catch (ProjectionUnavailableException e) {
            log.warn("skipping mqtt publish for provider {}: {}", message.providerId(), e.getMessage());
            return;
        }
        Zone zone = projector.zoneFor(message);

        Location local = projectQuietly(base, message, "local", zone);
        if (local != null) {
            publish(TopicNames.locationUpdates(TopicNames.MQTT_CRS_LOCAL, message.providerId()), local);
        }
        Location wgs84 = projectQuietly(base, message, CrsWhitelist.WGS84, zone);
        if (wgs84 != null) {
            publish(TopicNames.locationUpdates(TopicNames.MQTT_CRS_EPSG4326, message.providerId()), wgs84);
        }

        TrackableMotion motion = projector.motionOf(message, base);
        if (motion != null) {
            if (local != null) {
                publishMotion(TopicNames.MQTT_CRS_LOCAL, motionWith(motion, local));
            }
            if (wgs84 != null) {
                publishMotion(TopicNames.MQTT_CRS_EPSG4326, motionWith(motion, wgs84));
            }
        }

        if (message.isProximity()) {
            publishProximity(message);
        }
    }

    /**
     * 围栏事件发三处：围栏本身、涉及的 trackable、涉及的 provider。
     *
     * <p>三处都要发，因为订阅方关注的维度不同（可视化按围栏订，跟踪应用按 trackable 订，
     * 设备厂商按 provider 订）。只发围栏主题时另外两类订阅方永远收不到。
     */
    public void publishFenceEvent(FenceEvent event) {
        if (event.fenceId() == null) {
            return;
        }
        String payload = serialize(event);
        if (payload == null) {
            return;
        }
        send(TopicNames.fenceEvent(event.fenceId().toString()), payload);
        if (event.trackableId() != null) {
            send(TopicNames.fenceEventForTrackable(event.trackableId().toString()), payload);
        }
        if (event.providerId() != null && !event.providerId().isBlank()) {
            send(TopicNames.fenceEventForProvider(event.providerId()), payload);
        }
    }

    /** 碰撞事件按涉及的每一方各发一条（双方各订各的，谁都不该漏）。 */
    public void publishCollisionEvent(CollisionEvent event) {
        if (event.collisions() == null || event.collisions().isEmpty()) {
            return;
        }
        String payload = serialize(event);
        if (payload == null) {
            return;
        }
        Set<String> trackableIds = new LinkedHashSet<>();
        for (Collision collision : event.collisions()) {
            if (collision != null && collision.id() != null && !collision.id().isBlank()) {
                trackableIds.add(collision.id());
            }
        }
        trackableIds.forEach(trackableId -> send(TopicNames.collisionEvent(trackableId), payload));
    }

    /**
     * 接近型上报：位置由 zone 补全，没有坐标可投。
     *
     * <p>只在这里发一次（没有 local/epsg4326 两档）：{@code Proximity} 本来就不带坐标，
     * 投影没有意义。
     */
    private void publishProximity(LocationMessage message) {
        if (message.zoneId() == null || message.zoneId().isBlank()) {
            log.debug("proximity from provider {} has no zone, not published", message.providerId());
            return;
        }
        ProximityProviderType type = proximityTypeOf(message.providerType());
        if (type == null) {
            log.debug("proximity from provider {} has non-proximity provider_type '{}', not published",
                    message.providerId(), message.providerType());
            return;
        }
        Proximity proximity = new Proximity(message.source(), type, message.providerId(),
                message.timestampGenerated(), message.timestampSent(), message.accuracy(), message.properties());
        publish(TopicNames.proximityUpdate(message.zoneId(), message.providerId()), proximity);
    }

    private void publishMotion(String crsSegment, TrackableMotion motion) {
        publish(TopicNames.trackableMotions(crsSegment, motion.id().toString()), motion);
    }

    private static TrackableMotion motionWith(TrackableMotion motion, Location location) {
        return new TrackableMotion(motion.id(), motion.name(), motion.extrusion(),
                motion.geometry(), location, motion.properties());
    }

    /** 投影失败只影响这一条：MQTT 侧没有订阅可回 error，只能记日志 + 少发一条。 */
    private Location projectQuietly(Location base, LocationMessage message, String crs, Zone zone) {
        try {
            return projector.projectTo(base, message, crs, zone);
        } catch (RuntimeException e) {
            // 包含 ProjectionUnavailableException（无 zone 却要 local）与 CrsException：
            // 两种都只意味着这一条投不出去，不能影响另一档投影和后续消息
            log.debug("cannot project location of provider {} to {}: {}",
                    message.providerId(), crs, e.getMessage());
            return null;
        }
    }

    private void publish(String topic, Object payload) {
        String json = serialize(payload);
        if (json != null) {
            send(topic, json);
        }
    }

    private void send(String topic, String json) {
        if (transport == null) {
            return;
        }
        transport.publish(topic, json, qos);
    }

    private String serialize(Object payload) {
        try {
            return mapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            log.error("payload is not serializable, dropped: {}", e.getOriginalMessage());
            return null;
        }
    }

    private static ProximityProviderType proximityTypeOf(String wire) {
        if (wire == null || wire.isBlank()) {
            return null;
        }
        try {
            return ProximityProviderType.from(wire);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
