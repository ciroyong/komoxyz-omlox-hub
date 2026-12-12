package com.komoxyz.hub.stream.service;

import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.event.CollisionEvent;
import com.komoxyz.hub.common.model.event.FenceEvent;
import com.komoxyz.hub.common.model.location.Location;
import com.komoxyz.hub.common.model.location.TrackableMotion;
import com.komoxyz.hub.stream.domain.CrsProjector;
import com.komoxyz.hub.stream.domain.ProjectionUnavailableException;
import com.komoxyz.hub.stream.domain.SessionSink;
import com.komoxyz.hub.stream.domain.Subscription;
import com.komoxyz.hub.stream.domain.SubscriptionFilter;
import com.komoxyz.hub.stream.domain.SubscriptionRegistry;
import com.komoxyz.hub.stream.domain.WsEnvelope;
import com.komoxyz.hub.stream.support.LocationMessage;
import com.komoxyz.hub.stream.support.TopicNames;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * 广播编排：过滤 → 投影 → 逐订阅投递。
 *
 * <p>三条不可动摇的规则：
 * <ol>
 *   <li><b>每帧只带一条 payload，但 payload 永远是数组</b>。按订阅投递（而不是按会话合并）
 *       是因为每个订阅有各自的 {@code subscription_id} 与 {@code crs}，合并就分不清谁是谁。</li>
 *   <li><b>单订阅异常隔离</b>：某个订阅投不出来（local 但无 zone）只给它发 error，
 *       其余订阅照常收。</li>
 *   <li><b>没有任何订阅命中就不发帧</b>。空数组没有任何语义，只会让客户端空转。</li>
 * </ol>
 *
 * <p>顺序：本服务不做排序，也不缓存"最新值"。消息顺序由 RocketMQ 的顺序投递保证，
 * 这里再加一层缓冲只会把延迟做大。
 */
public class BroadcastService {

    private static final Logger log = LoggerFactory.getLogger(BroadcastService.class);

    private final SubscriptionRegistry registry;
    private final CrsProjector projector;
    private final SessionSink sink;

    public BroadcastService(SubscriptionRegistry registry, CrsProjector projector, SessionSink sink) {
        this.registry = registry;
        this.projector = projector;
        this.sink = sink;
    }

    /** 一条归一化位置：{@code locations} 与 {@code trackable_motions} 两个 topic 都要照顾。 */
    public void onLocation(LocationMessage message) {
        Location base;
        try {
            base = projector.baseLocation(message);
        } catch (ProjectionUnavailableException e) {
            // 没有 wgs84 的消息无法变成 Location：宁可丢这一帧，也不发一条坐标缺失的 Location
            log.warn("dropping location for provider {}: {}", message.providerId(), e.getMessage());
            return;
        }
        Zone zone = projector.zoneFor(message);
        List<Subscription> locationSubs = registry.byTopic(TopicNames.WS_LOCATIONS);
        for (Subscription subscription : locationSubs) {
            if (!SubscriptionFilter.accept(subscription, base, message.trackableId(), message.zoneId())) {
                continue;
            }
            dispatch(subscription, base, message, zone);
        }
        TrackableMotion motion = projector.motionOf(message, base);
        if (motion == null) {
            return;
        }
        for (Subscription subscription : registry.byTopic(TopicNames.WS_TRACKABLE_MOTIONS)) {
            if (!SubscriptionFilter.accept(subscription, base, message.trackableId(), message.zoneId())) {
                continue;
            }
            dispatch(subscription, motion, message, zone);
        }
    }

    public void onFenceEvent(FenceEvent event) {
        for (Subscription subscription : registry.byTopic(TopicNames.WS_FENCE_EVENTS)) {
            if (!SubscriptionFilter.acceptFenceEvent(subscription, event)) {
                continue;
            }
            try {
                sink.send(subscription.sessionId(), WsEnvelope.message(subscription, List.of(event)));
            } catch (RuntimeException e) {
                log.warn("failed to deliver fence event {} to subscription {}: {}",
                        event.id(), subscription.id(), e.getMessage());
            }
        }
    }

    public void onCollisionEvent(CollisionEvent event) {
        for (Subscription subscription : registry.byTopic(TopicNames.WS_COLLISION_EVENTS)) {
            if (!SubscriptionFilter.acceptCollisionEvent(subscription, event)) {
                continue;
            }
            try {
                Object payload = projector.project(subscription, event, null, null);
                sink.send(subscription.sessionId(), WsEnvelope.message(subscription, List.of(payload)));
            } catch (ProjectionUnavailableException e) {
                sink.send(subscription.sessionId(), WsEnvelope.error(e.getMessage()));
            } catch (RuntimeException e) {
                log.warn("failed to deliver collision event {} to subscription {}: {}",
                        event.id(), subscription.id(), e.getMessage());
            }
        }
    }

    private void dispatch(Subscription subscription, Object payload, LocationMessage source, Zone zone) {
        try {
            Object projected = projector.project(subscription, payload, source, zone);
            sink.send(subscription.sessionId(), WsEnvelope.message(subscription, List.of(projected)));
        } catch (ProjectionUnavailableException e) {
            // 只惩罚这一个订阅：它要的坐标系这条消息给不出来
            sink.send(subscription.sessionId(), WsEnvelope.error(e.getMessage()));
        } catch (RuntimeException e) {
            log.warn("failed to project payload for subscription {} (topic={}): {}",
                    subscription.id(), subscription.topic(), e.getMessage());
            sink.send(subscription.sessionId(), WsEnvelope.error("projection failed: " + e.getMessage()));
        }
    }
}
