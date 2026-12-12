package com.komoxyz.hub.stream.domain;

import com.komoxyz.hub.common.crs.CrsWhitelist;
import com.komoxyz.hub.common.crs.DefaultCrsService;
import com.komoxyz.hub.common.enums.CollisionEventType;
import com.komoxyz.hub.common.enums.FenceEventType;
import com.komoxyz.hub.common.enums.ProviderType;
import com.komoxyz.hub.common.model.event.CollisionEvent;
import com.komoxyz.hub.common.model.event.FenceEvent;
import com.komoxyz.hub.common.model.location.Collision;
import com.komoxyz.hub.common.model.location.Location;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.stream.support.TestMessages;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 八项过滤，每项一例。
 *
 * <p>最容易被实现反的是 {@code accuracy}：它是<b>上界</b>。订阅 {@code accuracy=0.3}
 * 表示"只要 0.3m 以内的"，所以 0.5 精度的位置<b>不该</b>收到。
 * 写成相等匹配或下界都不会报错，只会让客户端拿到错的数据。
 *
 * <p>另一条硬规则：<b>订了某字段但消息没有该字段 = 不匹配</b>。
 * "缺少就放行"会让 zone_id 过滤把围栏事件/碰撞事件全放进去。
 */
class SubscriptionFilterTest {

    private final DefaultCrsService crsService = new DefaultCrsService(CrsWhitelist.defaults(), null);

    private static Subscription sub(String topic, Map<String, String> params) {
        return new Subscription(1L, "s1", topic, params, OffsetDateTime.parse("2026-12-11T10:00:00Z"));
    }

    private static Location location(String providerId, String source, ProviderType type,
                                     Double accuracy, Integer floor) {
        return new Location(Point.of(12.0005, 51.0005), source, type, providerId,
                null, null, CrsWhitelist.WGS84, null, accuracy, floor, null, null, null, null,
                null, null, null);
    }

    @Test
    @DisplayName("provider_id：精确匹配，支持逗号分隔多个")
    void providerId() {
        Location matched = location(TestMessages.PROVIDER, TestMessages.SOURCE, ProviderType.UWB, 0.5, 2);
        assertTrue(SubscriptionFilter.accept(sub("locations", Map.of("provider_id", TestMessages.PROVIDER)),
                matched, null, null));
        assertTrue(SubscriptionFilter.accept(sub("locations", Map.of("provider_id", "x,y," + TestMessages.PROVIDER)),
                matched, null, null));
        assertFalse(SubscriptionFilter.accept(sub("locations", Map.of("provider_id", "zz:stream:b")),
                matched, null, null));
    }

    @Test
    @DisplayName("source：精确匹配")
    void source() {
        Location matched = location(TestMessages.PROVIDER, TestMessages.SOURCE, ProviderType.UWB, 0.5, 2);
        assertTrue(SubscriptionFilter.accept(sub("locations", Map.of("source", TestMessages.SOURCE)),
                matched, null, null));
        assertFalse(SubscriptionFilter.accept(sub("locations", Map.of("source", "other")), matched, null, null));
    }

    @Test
    @DisplayName("provider_type：按 wire 值匹配（大小写不敏感），枚举名不是 wire 值")
    void providerType() {
        Location matched = location(TestMessages.PROVIDER, TestMessages.SOURCE, ProviderType.UWB, 0.5, 2);
        assertTrue(SubscriptionFilter.accept(sub("locations", Map.of("provider_type", "uwb")), matched, null, null));
        assertTrue(SubscriptionFilter.accept(sub("locations", Map.of("provider_type", "UWB")), matched, null, null),
                "过滤值大小写不敏感");

        // BLE_AOA 的 wire 值是 ble-aoa（连字符）：拿枚举名当过滤值必须不匹配
        Location bleAoa = location(TestMessages.PROVIDER, TestMessages.SOURCE, ProviderType.BLE_AOA, 0.5, 2);
        assertTrue(SubscriptionFilter.accept(sub("locations", Map.of("provider_type", "ble-aoa")),
                bleAoa, null, null));
        assertFalse(SubscriptionFilter.accept(sub("locations", Map.of("provider_type", "BLE_AOA")),
                bleAoa, null, null));
    }

    @Test
    @DisplayName("accuracy 是上界：accuracy=0.3 的订阅收不到 0.5 精度的位置")
    void accuracyIsUpperBound() {
        Location coarse = location(TestMessages.PROVIDER, TestMessages.SOURCE, ProviderType.UWB, 0.5, 2);
        Location fine = location(TestMessages.PROVIDER, TestMessages.SOURCE, ProviderType.UWB, 0.2, 2);

        assertFalse(SubscriptionFilter.accept(sub("locations", Map.of("accuracy", "0.3")), coarse, null, null));
        assertTrue(SubscriptionFilter.accept(sub("locations", Map.of("accuracy", "0.3")), fine, null, null));
        // 0.5 <= 0.5 也成立：边界必须包含
        assertTrue(SubscriptionFilter.accept(sub("locations", Map.of("accuracy", "0.5")), coarse, null, null));
    }

    @Test
    @DisplayName("floor：精确匹配")
    void floor() {
        Location second = location(TestMessages.PROVIDER, TestMessages.SOURCE, ProviderType.UWB, 0.5, 2);
        assertTrue(SubscriptionFilter.accept(sub("locations", Map.of("floor", "2")), second, null, null));
        assertFalse(SubscriptionFilter.accept(sub("locations", Map.of("floor", "3")), second, null, null));
    }

    @Test
    @DisplayName("zone_id：来自消息（Location 里没有 zone 字段）")
    void zoneId() {
        Location matched = location(TestMessages.PROVIDER, TestMessages.SOURCE, ProviderType.UWB, 0.5, 2);
        assertTrue(SubscriptionFilter.accept(sub("locations", Map.of("zone_id", TestMessages.ZONE_ID)),
                matched, null, TestMessages.ZONE_ID));
        assertFalse(SubscriptionFilter.accept(sub("locations", Map.of("zone_id", "other")),
                matched, null, TestMessages.ZONE_ID));
        // 消息没有 zone 时订了 zone_id 就不匹配（不能"缺少就放行"）
        assertFalse(SubscriptionFilter.accept(sub("locations", Map.of("zone_id", TestMessages.ZONE_ID)),
                matched, null, null));
    }

    @Test
    @DisplayName("id：匹配 trackable_id")
    void trackableId() {
        Location matched = location(TestMessages.PROVIDER, TestMessages.SOURCE, ProviderType.UWB, 0.5, 2);
        assertTrue(SubscriptionFilter.accept(sub("trackable_motions", Map.of("id", TestMessages.TRACKABLE)),
                matched, TestMessages.TRACKABLE, null));
        assertFalse(SubscriptionFilter.accept(sub("trackable_motions", Map.of("id", "other")),
                matched, TestMessages.TRACKABLE, null));
    }

    @Test
    @DisplayName("crs 不是过滤，是投影参数：只做合法性校验")
    void crsIsProjectionParameterNotFilter() {
        Location matched = location(TestMessages.PROVIDER, TestMessages.SOURCE, ProviderType.UWB, 0.5, 2);
        // 带 crs 的订阅照常匹配位置
        assertTrue(SubscriptionFilter.accept(sub("locations", Map.of("crs", "EPSG:32632")), matched, null, null));
        // 但 subscribe 期要拦住不在白名单里的值
        assertTrue(SubscriptionFilter.validate(Map.of("crs", "EPSG:32632"), crsService).isEmpty());
        Optional<String> invalid = SubscriptionFilter.validate(Map.of("crs", "EPSG:99999"), crsService);
        assertTrue(invalid.isPresent());
        assertTrue(invalid.get().contains("unsupported crs"));
    }

    @Test
    @DisplayName("参数校验：accuracy 非数字、floor 非整数都要在 subscribe 期拒绝")
    void validateRejectsMalformedNumbers() {
        assertTrue(SubscriptionFilter.validate(Map.of("accuracy", "abc"), crsService).isPresent());
        assertTrue(SubscriptionFilter.validate(Map.of("floor", "1,x"), crsService).isPresent());
        assertTrue(SubscriptionFilter.validate(Map.of("accuracy", "0.5", "floor", "1,2"), crsService).isEmpty());
    }

    @Test
    @DisplayName("围栏事件：provider_id 与 trackable id 可用；订了 source/zone_id 就不匹配")
    void fenceEventFilters() {
        FenceEvent event = new FenceEvent(UUID.randomUUID(),
                UUID.fromString("6c6c6c6c-0000-0000-0000-000000000005"), FenceEventType.REGION_ENTRY,
                TestMessages.PROVIDER, TestMessages.trackableId(), List.of(TestMessages.trackableId()),
                "foreign-1", OffsetDateTime.now(), null, null);

        assertTrue(SubscriptionFilter.acceptFenceEvent(sub("fence_events", Map.of()), event));
        assertTrue(SubscriptionFilter.acceptFenceEvent(
                sub("fence_events", Map.of("provider_id", TestMessages.PROVIDER)), event));
        assertTrue(SubscriptionFilter.acceptFenceEvent(
                sub("fence_events", Map.of("id", TestMessages.TRACKABLE)), event));
        assertFalse(SubscriptionFilter.acceptFenceEvent(
                sub("fence_events", Map.of("provider_id", "zz:stream:b")), event));
        // 事件体里没有 source/zone，订了就不可能匹配
        assertFalse(SubscriptionFilter.acceptFenceEvent(
                sub("fence_events", Map.of("zone_id", TestMessages.ZONE_ID)), event));
    }

    @Test
    @DisplayName("碰撞事件：id/floor 任一方命中即可")
    void collisionEventFilters() {
        Collision first = new Collision(TestMessages.TRACKABLE, "trackable", Point.of(12.0, 51.0), null, 2);
        Collision second = new Collision("6c6c6c6c-0000-0000-0000-0000000000a2", "trackable",
                Point.of(12.0001, 51.0), null, 3);
        CollisionEvent event = new CollisionEvent(UUID.randomUUID(), CollisionEventType.COLLISION_START,
                OffsetDateTime.now(), null, OffsetDateTime.now(), List.of(first, second), null, 0.4);

        assertTrue(SubscriptionFilter.acceptCollisionEvent(sub("collision_events", Map.of()), event));
        assertTrue(SubscriptionFilter.acceptCollisionEvent(
                sub("collision_events", Map.of("id", "6c6c6c6c-0000-0000-0000-0000000000a2")), event));
        assertTrue(SubscriptionFilter.acceptCollisionEvent(sub("collision_events", Map.of("floor", "3")), event));
        assertFalse(SubscriptionFilter.acceptCollisionEvent(sub("collision_events", Map.of("floor", "4")), event));
        // 碰撞事件没有 provider，订了 provider_id 就不匹配
        assertFalse(SubscriptionFilter.acceptCollisionEvent(
                sub("collision_events", Map.of("provider_id", TestMessages.PROVIDER)), event));
    }

    @Test
    @DisplayName("未提供任何参数 = 不限制")
    void emptyParamsAcceptEverything() {
        Location matched = location(TestMessages.PROVIDER, TestMessages.SOURCE, ProviderType.UWB, null, null);
        assertTrue(SubscriptionFilter.accept(sub("locations", Map.of()), matched, null, null));
        // accuracy 缺失时，订了 accuracy 的订阅不匹配（无法证明满足上界）
        assertFalse(SubscriptionFilter.accept(sub("locations", Map.of("accuracy", "1")), matched, null, null));
    }
}
