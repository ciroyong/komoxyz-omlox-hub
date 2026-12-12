package com.komoxyz.hub.stream.domain;

import com.komoxyz.hub.common.crs.CrsWhitelist;
import com.komoxyz.hub.common.crs.DefaultCrsService;
import com.komoxyz.hub.common.model.event.CollisionEvent;
import com.komoxyz.hub.common.model.event.FenceEvent;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.common.model.location.Collision;
import com.komoxyz.hub.common.model.location.Location;
import com.komoxyz.hub.common.model.location.TrackableMotion;
import com.komoxyz.hub.stream.repository.ZoneSnapshotRepository;
import com.komoxyz.hub.stream.support.LocationMessage;
import com.komoxyz.hub.stream.support.TestJson;
import com.komoxyz.hub.stream.support.TestMessages;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 投影是订阅级的，且 local 缺 zone 时必须拒绝。
 *
 * <p>这里打的是两个"错了也不报错"的点：
 * <ul>
 *   <li>一次投影复用给多个订阅 —— 两个订阅会拿到同一组数字（断言两者必须不同）</li>
 *   <li>没有 zone 时把 wgs84 的值贴个 local 标签发出去 —— 客户端会把点画到赤道附近</li>
 * </ul>
 */
class CrsProjectorTest {

    private DefaultCrsService crsService;
    private CrsProjector projector;

    @BeforeEach
    void setUp() {
        crsService = new DefaultCrsService(CrsWhitelist.defaults(), null);
        ZoneSnapshotRepository zones = mock(ZoneSnapshotRepository.class);
        when(zones.findById(anyString())).thenReturn(Optional.empty());
        when(zones.findByForeignId(anyString())).thenReturn(Optional.empty());
        projector = new CrsProjector(crsService, new ZoneResolver(zones), TestJson.mapper());
    }

    private static Subscription sub(String topic, String crs) {
        return new Subscription(1L, "s1", topic,
                crs == null ? Map.of() : Map.of("crs", crs),
                OffsetDateTime.parse("2026-12-11T10:00:00Z"));
    }

    @Test
    @DisplayName("crs 是订阅级的：同一条消息投出两个不同坐标")
    void projectionIsPerSubscription() {
        LocationMessage message = TestMessages.withLocal();
        Location base = projector.baseLocation(message);

        Location local = (Location) projector.project(sub("locations", "local"), base, message, null);
        Location utm = (Location) projector.project(sub("locations", "EPSG:32632"), base, message, null);

        // local 用的是上报时的原始坐标（不是 wgs84 反算）
        assertArrayEquals(new double[]{100.0, 200.0}, local.position().coordinates(), 1e-9);
        assertEquals("local", local.crs());

        assertEquals("EPSG:32632", utm.crs());
        double[] expected = crsService.project(base.position(), "EPSG:32632").coordinates();
        assertArrayEquals(expected, utm.position().coordinates(), 1e-6);
        assertTrue(Math.abs(utm.position().x() - local.position().x()) > 1,
                "两个订阅必须拿到不同的坐标，不能投影一次复用");
    }

    @Test
    @DisplayName("缺省 crs：位置类按 local，碰撞事件按 EPSG:4326")
    void defaultCrsDependsOnTopic() {
        assertEquals("local", projector.effectiveCrs(sub("locations", null)));
        assertEquals("local", projector.effectiveCrs(sub("trackable_motions", null)));
        assertEquals(CrsWhitelist.WGS84, projector.effectiveCrs(sub("collision_events", null)));
    }

    @Test
    @DisplayName("要 local 但算不出 zone：抛 ProjectionUnavailable，不许用 wgs84 冒充")
    void localWithoutZoneIsRejected() {
        LocationMessage message = TestMessages.withoutLocal();
        Location base = projector.baseLocation(message);

        ProjectionUnavailableException error = assertThrows(ProjectionUnavailableException.class,
                () -> projector.project(sub("locations", "local"), base, message, null));
        assertTrue(error.getMessage().contains(TestMessages.SOURCE));
    }

    @Test
    @DisplayName("上报本身不是 local 也不影响 EPSG 投影（同一帧只有 local 缺席）")
    void epsgProjectionWorksWithoutZone() {
        LocationMessage message = TestMessages.withoutLocal();
        Location base = projector.baseLocation(message);

        Location utm = (Location) projector.project(sub("locations", "EPSG:32632"), base, message, null);
        assertEquals("EPSG:32632", utm.crs());
        assertNotNull(utm.position());
    }

    @Test
    @DisplayName("碰撞事件只支持 EPSG:4326：要 local 时拒绝而不是半投")
    void collisionEventRefusesOtherCrs() {
        CollisionEvent event = new CollisionEvent(UUID.randomUUID(),
                com.komoxyz.hub.common.enums.CollisionEventType.COLLISION_START,
                OffsetDateTime.now(), null, OffsetDateTime.now(),
                List.of(new Collision(TestMessages.TRACKABLE, "trackable", Point.of(12.0, 51.0), null, 1)),
                null, 0.4);

        assertSame(event, projector.project(sub("collision_events", null), event, null, null));
        assertThrows(ProjectionUnavailableException.class,
                () -> projector.project(sub("collision_events", "local"), event, null, null));
    }

    @Test
    @DisplayName("围栏事件没有坐标：原样投出")
    void fenceEventPassesThrough() {
        FenceEvent event = new FenceEvent(UUID.randomUUID(), UUID.randomUUID(),
                com.komoxyz.hub.common.enums.FenceEventType.REGION_ENTRY, TestMessages.PROVIDER,
                TestMessages.trackableId(), null, null, OffsetDateTime.now(), null, null);
        assertSame(event, projector.project(sub("fence_events", "local"), event, null, null));
    }

    @Test
    @DisplayName("baseLocation：字段按 wire 值带过来，crs 显式标成 EPSG:4326")
    void baseLocationMapsWireValues() {
        Location location = projector.baseLocation(TestMessages.withLocal());

        assertEquals(TestMessages.PROVIDER, location.providerId());
        assertEquals(TestMessages.SOURCE, location.source());
        assertEquals("uwb", location.providerType().wire());
        assertEquals(CrsWhitelist.WGS84, location.crs());
        assertEquals(0.5, location.accuracy());
        assertEquals(2, location.floor());
        assertEquals(1.2, location.speed());
        assertEquals(90.0, location.course());
        assertEquals(TestMessages.TS, location.timestampGenerated());
        assertArrayEquals(new double[]{12.0005, 51.0005}, location.position().coordinates(), 1e-9);
    }

    @Test
    @DisplayName("motion：没有 trackable_id 时不产出 motion")
    void motionRequiresTrackableId() {
        LocationMessage message = TestMessages.withoutLocal();
        Location base = projector.baseLocation(message);

        assertNull(projector.motionOf(message, base));

        TrackableMotion motion = projector.motionOf(TestMessages.withLocal(), base);
        assertNotNull(motion);
        assertEquals(TestMessages.trackableId(), motion.id());
        assertSame(base, motion.location());
    }
}
