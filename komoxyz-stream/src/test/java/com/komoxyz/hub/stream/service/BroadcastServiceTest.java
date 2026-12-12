package com.komoxyz.hub.stream.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.crs.CrsWhitelist;
import com.komoxyz.hub.common.crs.DefaultCrsService;
import com.komoxyz.hub.common.enums.FenceEventType;
import com.komoxyz.hub.common.model.event.FenceEvent;
import com.komoxyz.hub.common.model.location.Location;
import com.komoxyz.hub.common.model.location.TrackableMotion;
import com.komoxyz.hub.stream.domain.CrsProjector;
import com.komoxyz.hub.stream.domain.SessionSink;
import com.komoxyz.hub.stream.domain.Subscription;
import com.komoxyz.hub.stream.domain.SubscriptionRegistry;
import com.komoxyz.hub.stream.domain.WsEnvelope;
import com.komoxyz.hub.stream.domain.ZoneResolver;
import com.komoxyz.hub.stream.repository.ZoneSnapshotRepository;
import com.komoxyz.hub.stream.support.TestJson;
import com.komoxyz.hub.stream.support.TestMessages;
import com.komoxyz.hub.stream.support.TopicNames;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 广播编排：单订阅失败不能拖垮别人，没命中就不发帧。
 *
 * <p>这两条错了都不会抛异常：一条 local 无 zone 的消息把整个消费线程炸掉时，
 * 客户端只表现为"推送停了"；发空数组时，客户端表现为"推送在跑但全是空"。
 */
class BroadcastServiceTest {

    private final ObjectMapper mapper = TestJson.mapper();
    private SubscriptionRegistry registry;
    private RecordingSink sink;
    private BroadcastService service;

    @BeforeEach
    void setUp() {
        registry = new SubscriptionRegistry(Clock.fixed(Instant.parse("2026-12-11T10:00:00Z"), ZoneOffset.UTC));
        ZoneSnapshotRepository zones = mock(ZoneSnapshotRepository.class);
        when(zones.findById(anyString())).thenReturn(Optional.empty());
        when(zones.findByForeignId(anyString())).thenReturn(Optional.empty());
        CrsProjector projector = new CrsProjector(new DefaultCrsService(CrsWhitelist.defaults(), null),
                new ZoneResolver(zones), mapper);
        sink = new RecordingSink();
        service = new BroadcastService(registry, projector, sink);
    }

    @Test
    @DisplayName("local 无 zone：只给该订阅发 error，其他订阅照常收到 EPSG:32632 的消息")
    void localWithoutZoneDoesNotBreakOtherSubscriptions() {
        Subscription local = registry.register("s-local", TopicNames.WS_LOCATIONS, Map.of("crs", "local"));
        Subscription utm = registry.register("s-utm", TopicNames.WS_LOCATIONS, Map.of("crs", "EPSG:32632"));

        service.onLocation(TestMessages.withoutLocal());

        List<WsEnvelope> toLocal = sink.forSession("s-local");
        assertEquals(1, toLocal.size());
        assertEquals(WsEnvelope.EVENT_ERROR, toLocal.get(0).event());
        assertTrue(toLocal.get(0).message().contains(TestMessages.SOURCE));

        List<WsEnvelope> toUtm = sink.forSession("s-utm");
        assertEquals(1, toUtm.size(), "另一个订阅必须照常收到，不能被别人的投影失败连累");
        assertEquals(WsEnvelope.EVENT_MESSAGE, toUtm.get(0).event());
        assertEquals(utm.id(), toUtm.get(0).subscriptionId());
        Location delivered = assertInstanceOf(Location.class, toUtm.get(0).payload().get(0));
        assertEquals("EPSG:32632", delivered.crs());
        assertTrue(local.id() != utm.id());
    }

    @Test
    @DisplayName("没有任何订阅命中就不发帧：空数组会让客户端空转")
    void noSubscribersMeansNoFrames() {
        service.onLocation(TestMessages.withLocal());
        service.onFenceEvent(fenceEvent());

        assertTrue(sink.all().isEmpty());
    }

    @Test
    @DisplayName("一条位置同时喂 locations 与 trackable_motions：两个 topic 各自的订阅都收到")
    void locationFeedsBothTopics() {
        registry.register("s-loc", TopicNames.WS_LOCATIONS, Map.of());
        registry.register("s-motion", TopicNames.WS_TRACKABLE_MOTIONS, Map.of());

        service.onLocation(TestMessages.withLocal());

        List<WsEnvelope> toLoc = sink.forSession("s-loc");
        assertEquals(1, toLoc.size());
        Location location = assertInstanceOf(Location.class, toLoc.get(0).payload().get(0));
        // 缺省 crs 是 local，且用的是上报时的原始 local 坐标
        assertEquals("local", location.crs());

        List<WsEnvelope> toMotion = sink.forSession("s-motion");
        assertEquals(1, toMotion.size());
        TrackableMotion motion = assertInstanceOf(TrackableMotion.class, toMotion.get(0).payload().get(0));
        assertEquals(TestMessages.trackableId(), motion.id());
    }

    @Test
    @DisplayName("过滤不通过就不发帧：accuracy=0.3 的订阅收不到 0.5 精度的位置")
    void filteredOutMessagesAreNotDelivered() {
        registry.register("s", TopicNames.WS_LOCATIONS, Map.of("accuracy", "0.3"));

        service.onLocation(TestMessages.withLocal());

        assertTrue(sink.forSession("s").isEmpty());
    }

    @Test
    @DisplayName("围栏事件：payload 是事件本身，按 provider_id 过滤后投递")
    void fenceEventIsDelivered() {
        registry.register("s-match", TopicNames.WS_FENCE_EVENTS, Map.of("provider_id", TestMessages.PROVIDER));
        registry.register("s-miss", TopicNames.WS_FENCE_EVENTS, Map.of("provider_id", "zz:stream:b"));

        service.onFenceEvent(fenceEvent());

        List<WsEnvelope> matched = sink.forSession("s-match");
        assertEquals(1, matched.size());
        assertInstanceOf(FenceEvent.class, matched.get(0).payload().get(0));
        assertTrue(sink.forSession("s-miss").isEmpty());
    }

    private static FenceEvent fenceEvent() {
        return new FenceEvent(UUID.randomUUID(),
                UUID.fromString("6c6c6c6c-0000-0000-0000-000000000005"),
                FenceEventType.REGION_ENTRY, TestMessages.PROVIDER, TestMessages.trackableId(),
                List.of(TestMessages.trackableId()), "foreign-1",
                OffsetDateTime.parse("2026-12-11T10:00:00Z"), null, null);
    }

    private record Delivery(String sessionId, WsEnvelope envelope) {
    }

    private static final class RecordingSink implements SessionSink {

        private final List<Delivery> delivered = new ArrayList<>();

        @Override
        public void send(String sessionId, WsEnvelope envelope) {
            delivered.add(new Delivery(sessionId, envelope));
        }

        List<WsEnvelope> forSession(String sessionId) {
            return delivered.stream()
                    .filter(delivery -> delivery.sessionId().equals(sessionId))
                    .map(Delivery::envelope)
                    .toList();
        }

        List<Delivery> all() {
            return List.copyOf(delivered);
        }
    }
}
