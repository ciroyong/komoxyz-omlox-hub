package com.komoxyz.hub.stream.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.crs.CrsService;
import com.komoxyz.hub.stream.config.StreamProperties;
import com.komoxyz.hub.stream.domain.SessionSink;
import com.komoxyz.hub.stream.domain.Subscription;
import com.komoxyz.hub.stream.domain.SubscriptionFilter;
import com.komoxyz.hub.stream.domain.SubscriptionRegistry;
import com.komoxyz.hub.stream.domain.WsCommand;
import com.komoxyz.hub.stream.domain.WsEnvelope;
import com.komoxyz.hub.stream.support.TopicNames;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@code /api/v1/ws/socket}：omlox socket API 的入口。
 *
 * <p><b>不用 STOMP</b>：omlox 是自定义信封（{@code event}/{@code topic}/{@code subscription_id}/
 * {@code payload}），STOMP 的帧语义在这里一点用都没有，反而要求客户端用 STOMP 客户端。
 *
 * <p>三处必须写对、写错都不报错的细节：
 * <ol>
 *   <li><b>会话要套 {@link ConcurrentWebSocketSessionDecorator}</b>。位置、围栏、碰撞是三个
 *       独立的消费线程，可能同时写同一个连接；原生 {@code WebSocketSession} 不是线程安全的，
 *       并发写会抛 {@code TEXT_PARTIAL_WRITING} 或把两帧粘在一起，客户端只看到 JSON 解析失败。</li>
 *   <li><b>unknown topic 只回 error 不断连</b>：拼错一个 topic 不该让整个会话重建。</li>
 *   <li><b>关闭时清理订阅</b>：否则注册表里留着指向已死会话的订阅，每帧都要白跑一遍过滤，
 *       而且 {@code sub} 数量只增不减。</li>
 * </ol>
 */
@Component
public class SocketHandler extends TextWebSocketHandler implements SessionSink {

    private static final Logger log = LoggerFactory.getLogger(SocketHandler.class);

    private final ObjectMapper mapper;
    private final SubscriptionRegistry registry;
    private final CrsService crsService;
    private final int sendTimeLimitMs;
    private final int sendBufferBytes;

    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();

    public SocketHandler(ObjectMapper mapper, SubscriptionRegistry registry, CrsService crsService,
                         StreamProperties properties) {
        this.mapper = mapper;
        this.registry = registry;
        this.crsService = crsService;
        this.sendTimeLimitMs = properties.sendTimeLimitMs();
        this.sendBufferBytes = properties.sendBufferBytes();
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        WebSocketSession guarded = new ConcurrentWebSocketSessionDecorator(session, sendTimeLimitMs, sendBufferBytes);
        sessions.put(session.getId(), guarded);
        log.debug("socket session {} connected, total={}", session.getId(), sessions.size());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        String payload = message.getPayload();
        WsCommand command;
        try {
            command = mapper.readValue(payload, WsCommand.class);
        } catch (JsonProcessingException e) {
            send(session.getId(), WsEnvelope.error("invalid message: " + e.getOriginalMessage()));
            return;
        }
        if (command == null || command.event() == null) {
            send(session.getId(), WsEnvelope.error("message is missing event"));
            return;
        }
        switch (command.event()) {
            case WsCommand.EVENT_SUBSCRIBE -> handleSubscribe(session.getId(), command);
            case WsCommand.EVENT_UNSUBSCRIBE -> handleUnsubscribe(session.getId(), command);
            // 客户端可以对我们的 ping 回 pong，也可能发别的东西：都不是错误
            case "pong" -> log.trace("pong from session {}", session.getId());
            default -> send(session.getId(), WsEnvelope.error("unknown event: " + command.event()));
        }
    }

    private void handleSubscribe(String sessionId, WsCommand command) {
        String topic = command.topic();
        if (topic == null || topic.isBlank()) {
            send(sessionId, WsEnvelope.error("subscribe requires topic"));
            return;
        }
        if (!TopicNames.isWsTopic(topic)) {
            send(sessionId, WsEnvelope.error("unknown topic: " + topic));
            return;
        }
        Map<String, String> params = command.params() == null ? Map.of() : command.params();
        Optional<String> invalid = SubscriptionFilter.validate(params, crsService);
        if (invalid.isPresent()) {
            send(sessionId, WsEnvelope.error(invalid.get()));
            return;
        }
        Subscription subscription = registry.register(sessionId, topic, params);
        send(sessionId, WsEnvelope.subscribed(subscription));
    }

    private void handleUnsubscribe(String sessionId, WsCommand command) {
        Long subscriptionId = command.subscriptionId();
        if (subscriptionId == null) {
            send(sessionId, WsEnvelope.error("unsubscribe requires subscription_id"));
            return;
        }
        if (!registry.unregister(subscriptionId, sessionId)) {
            // 不存在 / 不属于这个会话，都是同一句：不泄露别人的订阅 id 是否存在
            send(sessionId, WsEnvelope.error("no subscription " + subscriptionId + " owned by this session"));
            return;
        }
        send(sessionId, WsEnvelope.unsubscribed(subscriptionId));
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(session.getId());
        int removed = registry.removeSession(session.getId());
        log.debug("socket session {} closed ({}), removed {} subscriptions, total={}",
                session.getId(), status, removed, sessions.size());
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        log.warn("transport error on session {}: {}", session.getId(), exception.getMessage());
    }

    @Override
    public void send(String sessionId, WsEnvelope envelope) {
        WebSocketSession session = sessions.get(sessionId);
        if (session == null) {
            // 已经断开：订阅清理在 afterConnectionClosed 里做，这里什么也不补
            return;
        }
        try {
            session.sendMessage(new TextMessage(mapper.writeValueAsString(envelope)));
        } catch (IOException | IllegalStateException e) {
            log.warn("failed to write to session {}: {}", sessionId, e.getMessage());
            closeQuietly(session);
        }
    }

    /**
     * 心跳：给活着的会话发 ping 帧。
     *
     * <p>没有它，任何中间代理都可能按自己的空闲超时单方面断链 —— 客户端和服务端
     * 都以为连接还在，直到下一次推送静默失败。
     */
    @Scheduled(fixedDelayString = "${komoxyz.stream.heartbeat-interval-ms:30000}")
    public void heartbeat() {
        if (sessions.isEmpty()) {
            return;
        }
        PingMessage ping = new PingMessage();
        for (Map.Entry<String, WebSocketSession> entry : sessions.entrySet()) {
            WebSocketSession session = entry.getValue();
            try {
                session.sendMessage(ping);
            } catch (IOException | IllegalStateException e) {
                log.info("ping failed on session {}, closing: {}", entry.getKey(), e.getMessage());
                closeQuietly(session);
            }
        }
    }

    /** 会话数（actuator gauge 用）。 */
    public int sessionCount() {
        return sessions.size();
    }

    private void closeQuietly(WebSocketSession session) {
        try {
            session.close(CloseStatus.SERVER_ERROR);
        } catch (IOException e) {
            log.debug("failed to close session {}: {}", session.getId(), e.getMessage());
        }
    }
}
