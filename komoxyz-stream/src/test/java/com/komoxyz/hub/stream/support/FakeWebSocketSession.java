package com.komoxyz.hub.stream.support;

import org.springframework.http.HttpHeaders;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketExtension;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;

import java.net.InetSocketAddress;
import java.net.URI;
import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 内存里的 {@link WebSocketSession}，把写出的帧收集起来供断言。
 *
 * <p>用桩而不是 Mockito 的 mock：{@code ConcurrentWebSocketSessionDecorator} 会先看
 * {@code isOpen()} 再决定丢不丢帧。mock 的默认值是 {@code false}，帧会被<b>静默丢弃</b>，
 * 测试照样"通过"（captor 拿不到东西时用 {@code atLeastOnce} 才会暴露，换成别处就漏了）。
 * 这里把 {@code open} 写成可变的真实状态，断链也能真实模拟。
 */
public class FakeWebSocketSession implements WebSocketSession {

    private final String id;
    private final Map<String, Object> attributes = new ConcurrentHashMap<>();
    private final List<WebSocketMessage<?>> sent = new CopyOnWriteArrayList<>();
    private volatile boolean open = true;
    private int textMessageSizeLimit = 8192;
    private int binaryMessageSizeLimit = 8192;

    public FakeWebSocketSession(String id) {
        this.id = id;
    }

    /** 收集到的全部出站帧（含 ping、pong 等控制帧）。 */
    public List<WebSocketMessage<?>> sent() {
        return new ArrayList<>(sent);
    }

    /** 只取文本帧的 payload，省掉调用方的类型转换。 */
    public List<String> textPayloads() {
        List<String> payloads = new ArrayList<>();
        for (WebSocketMessage<?> message : sent) {
            if (message instanceof TextMessage text) {
                payloads.add(text.getPayload());
            }
        }
        return payloads;
    }

    /** 最近一帧文本 payload；没有则返回 null。 */
    public String lastText() {
        List<String> payloads = textPayloads();
        return payloads.isEmpty() ? null : payloads.get(payloads.size() - 1);
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public URI getUri() {
        return URI.create("ws://localhost/api/v1/ws/socket");
    }

    @Override
    public HttpHeaders getHandshakeHeaders() {
        return new HttpHeaders();
    }

    @Override
    public Map<String, Object> getAttributes() {
        return attributes;
    }

    @Override
    public Principal getPrincipal() {
        return null;
    }

    @Override
    public InetSocketAddress getLocalAddress() {
        return null;
    }

    @Override
    public InetSocketAddress getRemoteAddress() {
        return null;
    }

    @Override
    public String getAcceptedProtocol() {
        return null;
    }

    @Override
    public void setTextMessageSizeLimit(int messageSizeLimit) {
        this.textMessageSizeLimit = messageSizeLimit;
    }

    @Override
    public int getTextMessageSizeLimit() {
        return textMessageSizeLimit;
    }

    @Override
    public void setBinaryMessageSizeLimit(int messageSizeLimit) {
        this.binaryMessageSizeLimit = messageSizeLimit;
    }

    @Override
    public int getBinaryMessageSizeLimit() {
        return binaryMessageSizeLimit;
    }

    @Override
    public List<WebSocketExtension> getExtensions() {
        return List.of();
    }

    @Override
    public void sendMessage(WebSocketMessage<?> message) {
        sent.add(message);
    }

    @Override
    public boolean isOpen() {
        return open;
    }

    @Override
    public void close() {
        this.open = false;
    }

    @Override
    public void close(CloseStatus status) {
        this.open = false;
    }
}
