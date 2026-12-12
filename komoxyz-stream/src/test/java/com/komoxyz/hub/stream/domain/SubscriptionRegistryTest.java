package com.komoxyz.hub.stream.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 订阅注册表的三条不变量 + 一条"刻意的缺失"。
 *
 * <p>这一层的错误全部是<b>静默</b>的：id 撞了只会让客户端取消到别人的订阅，
 * 没清理会话只会让内存缓慢增长。没有异常可等，只能靠断言。
 */
class SubscriptionRegistryTest {

    private final SubscriptionRegistry registry =
            new SubscriptionRegistry(Clock.fixed(Instant.parse("2026-12-11T10:00:00Z"), ZoneOffset.UTC));

    @Test
    @DisplayName("subscription_id 跨 topic 全局唯一：同 topic 两个订阅 id 不同，取消一个另一个照常收")
    void subscriptionIdsAreUniqueAcrossTopics() {
        Subscription first = registry.register("s1", "locations", Map.of("crs", "local"));
        Subscription second = registry.register("s1", "locations", Map.of("crs", "EPSG:32632"));
        Subscription otherTopic = registry.register("s1", "fence_events", Map.of());

        assertNotEquals(first.id(), second.id());
        assertNotEquals(second.id(), otherTopic.id());

        assertTrue(registry.unregister(first.id(), "s1"));
        List<Subscription> remaining = registry.byTopic("locations");
        assertEquals(1, remaining.size());
        assertEquals(second.id(), remaining.get(0).id());
    }

    @Test
    @DisplayName("越权取消：A 取消 B 的 subscription_id 失败，B 的订阅仍在")
    void cannotUnregisterSomeoneElsesSubscription() {
        Subscription owned = registry.register("session-b", "locations", Map.of());

        assertFalse(registry.unregister(owned.id(), "session-a"));
        assertEquals(1, registry.byTopic("locations").size());
    }

    @Test
    @DisplayName("连接关闭：该会话的订阅全部清掉，其他会话不受影响")
    void removeSessionClearsOnlyThatSession() {
        registry.register("s1", "locations", Map.of());
        registry.register("s1", "trackable_motions", Map.of());
        registry.register("s2", "locations", Map.of());

        assertEquals(2, registry.removeSession("s1"));
        assertEquals(1, registry.size());
        assertEquals(1, registry.byTopic("locations").size());
        assertEquals("s2", registry.byTopic("locations").get(0).sessionId());
    }

    @Test
    @DisplayName("不存在 unregisterByTopic：按 topic 取消会误杀同 topic 的其他订阅")
    void noUnregisterByTopicApi() {
        boolean hasByTopicUnregister = Arrays.stream(SubscriptionRegistry.class.getMethods())
                .anyMatch(method -> method.getName().toLowerCase().contains("unregisterbytopic"));
        assertFalse(hasByTopicUnregister, "按 topic 取消订阅的入口不允许存在");
    }
}
