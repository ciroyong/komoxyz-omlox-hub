package com.komoxyz.hub.stream.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.crs.CrsWhitelist;
import com.komoxyz.hub.common.crs.DefaultCrsService;
import com.komoxyz.hub.stream.config.StreamProperties;
import com.komoxyz.hub.stream.domain.Subscription;
import com.komoxyz.hub.stream.domain.SubscriptionRegistry;
import com.komoxyz.hub.stream.support.FakeWebSocketSession;
import com.komoxyz.hub.stream.support.TestJson;
import com.komoxyz.hub.stream.support.TestMessages;
import com.komoxyz.hub.stream.support.TopicNames;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;

import java.time.Clock;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * socket 命令层的四条硬规则：未知 topic 只回 error、订阅有 id、越权取消失败、关闭清空订阅。
 *
 * <p>这一层最容易被"看起来在用"掩盖的是最后一条：不清理时连接数是对的，
 * 只有订阅数缓慢增长、每帧多跑几次过滤 —— 线上看起来只是"越用越慢"。
 */
class SocketHandlerTest {

    private final ObjectMapper mapper = TestJson.mapper();
    private SubscriptionRegistry registry;
    private SocketHandler handler;
    private FakeWebSocketSession session;

    @BeforeEach
    void setUp() {
        registry = new SubscriptionRegistry(Clock.systemUTC());
        handler = new SocketHandler(mapper, registry,
                new DefaultCrsService(CrsWhitelist.defaults(), null), properties());
        session = new FakeWebSocketSession("s-1");
        handler.afterConnectionEstablished(session);
    }

    private static StreamProperties properties() {
        return new StreamProperties("komoxyz-stream", "local", "hub_location_normalized",
                "hub_fence_event", "hub_collision_event", "hub_entity_changed",
                60L, 30000L, List.of("*"), 1048576, 5000, 1048576);
    }

    private void send(FakeWebSocketSession target, String json) {
        handler.handleTextMessage(target, new TextMessage(json));
    }

    private JsonNode lastFrame(FakeWebSocketSession target) throws Exception {
        String text = target.lastText();
        assertTrue(text != null, "期望至少收到一帧，实际一帧都没有");
        return mapper.readTree(text);
    }

    @Test
    @DisplayName("未知 topic：回 error 且连接不断，之后还能正常订阅")
    void unknownTopicReturnsErrorWithoutClosing() throws Exception {
        send(session, "{\"event\":\"subscribe\",\"topic\":\"nope\"}");

        JsonNode error = lastFrame(session);
        assertEquals("error", error.get("event").asText());
        assertTrue(error.get("message").asText().contains("unknown topic"));
        assertTrue(session.isOpen(), "拼错 topic 不该让整个会话重建");
        assertEquals(1, handler.sessionCount());

        send(session, "{\"event\":\"subscribe\",\"topic\":\"locations\"}");
        assertEquals("subscribed", lastFrame(session).get("event").asText());
    }

    @Test
    @DisplayName("订阅成功：回 subscribed，带全局唯一的 subscription_id")
    void subscribeReturnsUniqueId() throws Exception {
        send(session, "{\"event\":\"subscribe\",\"topic\":\"locations\",\"params\":{\"crs\":\"local\"}}");
        JsonNode first = lastFrame(session);
        send(session, "{\"event\":\"subscribe\",\"topic\":\"locations\",\"params\":{\"crs\":\"EPSG:32632\"}}");
        JsonNode second = lastFrame(session);

        assertEquals("subscribed", first.get("event").asText());
        assertEquals(TopicNames.WS_LOCATIONS, first.get("topic").asText());
        assertNotEquals(first.get("subscription_id").asLong(), second.get("subscription_id").asLong());
        assertEquals(2, registry.size());
    }

    @Test
    @DisplayName("非法 crs 在订阅期就拒绝：不留到广播期每帧失败")
    void invalidCrsIsRejectedAtSubscribe() throws Exception {
        send(session, "{\"event\":\"subscribe\",\"topic\":\"locations\",\"params\":{\"crs\":\"EPSG:99999\"}}");

        JsonNode error = lastFrame(session);
        assertEquals("error", error.get("event").asText());
        assertTrue(error.get("message").asText().contains("unsupported crs"));
        assertEquals(0, registry.size());
    }

    @Test
    @DisplayName("非法 JSON 与缺 event：都是 error 帧，不断连")
    void malformedCommandsReturnError() throws Exception {
        send(session, "not json");
        assertEquals("error", lastFrame(session).get("event").asText());

        send(session, "{\"topic\":\"locations\"}");
        JsonNode error = lastFrame(session);
        assertEquals("error", error.get("event").asText());
        assertTrue(error.get("message").asText().contains("event"));
        assertTrue(session.isOpen());
    }

    @Test
    @DisplayName("越权取消：B 取消 A 的 subscription_id 失败，A 的订阅仍在")
    void cannotUnsubscribeOtherSessionsSubscription() throws Exception {
        send(session, "{\"event\":\"subscribe\",\"topic\":\"locations\"}");
        long subscriptionId = lastFrame(session).get("subscription_id").asLong();

        FakeWebSocketSession intruder = new FakeWebSocketSession("s-2");
        handler.afterConnectionEstablished(intruder);
        send(intruder, "{\"event\":\"unsubscribe\",\"subscription_id\":" + subscriptionId + "}");

        JsonNode error = lastFrame(intruder);
        assertEquals("error", error.get("event").asText());
        assertEquals(1, registry.size(), "别人的订阅不能被取消");

        send(session, "{\"event\":\"unsubscribe\",\"subscription_id\":" + subscriptionId + "}");
        JsonNode ack = lastFrame(session);
        assertEquals("unsubscribed", ack.get("event").asText());
        assertEquals(0, registry.size());
    }

    @Test
    @DisplayName("不存在 unsubscribeByTopic 的入口：客户端必须拿 subscription_id 取消")
    void unsubscribeRequiresSubscriptionId() throws Exception {
        send(session, "{\"event\":\"unsubscribe\",\"topic\":\"locations\"}");

        JsonNode error = lastFrame(session);
        assertEquals("error", error.get("event").asText());
        assertTrue(error.get("message").asText().contains("subscription_id"));
    }

    @Test
    @DisplayName("连接关闭：该会话的订阅与套接字全部清理")
    void connectionCloseClearsSubscriptions() {
        registry.register(session.getId(), TopicNames.WS_LOCATIONS, Map.of());
        registry.register(session.getId(), TopicNames.WS_TRACKABLE_MOTIONS, Map.of());
        Subscription other = registry.register("s-other", TopicNames.WS_LOCATIONS, Map.of());

        handler.afterConnectionClosed(session, CloseStatus.NORMAL);

        assertEquals(0, handler.sessionCount());
        assertEquals(1, registry.size(), "只清理这个会话，别的不动");
        assertEquals(other.id(), registry.byTopic(TopicNames.WS_LOCATIONS).get(0).id());
    }

    @Test
    @DisplayName("订阅参数原样传给 registry（过滤在广播期读，不在订阅期固化）")
    void subscribeParamsAreStoredVerbatim() throws Exception {
        send(session, "{\"event\":\"subscribe\",\"topic\":\"locations\",\"params\":{\"provider_id\":\""
                + TestMessages.PROVIDER + "\",\"accuracy\":\"0.5\"}}");

        assertEquals("subscribed", lastFrame(session).get("event").asText());
        Subscription subscription = registry.byTopic(TopicNames.WS_LOCATIONS).get(0);
        assertEquals(TestMessages.PROVIDER, subscription.param("provider_id"));
        assertEquals("0.5", subscription.param("accuracy"));
        assertFalse(subscription.params().isEmpty());
    }
}
