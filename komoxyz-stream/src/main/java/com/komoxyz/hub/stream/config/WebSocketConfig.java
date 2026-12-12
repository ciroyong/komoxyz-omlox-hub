package com.komoxyz.hub.stream.config;

import com.komoxyz.hub.common.api.ApiPaths;
import com.komoxyz.hub.stream.api.SocketHandler;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;

/**
 * WebSocket 端点注册。
 *
 * <p>路径只挂 {@link ApiPaths#WS_SOCKET}（{@code /api/v1/ws/socket}）：
 * 规范客户端与 DeepHub 存量集成方用的 {@code /deephub/v1|v2/ws/socket} 由网关改写，
 * <b>不要在这里挂第二套路径</b> —— 两套真实路径会让部署时的路径权限、日志、抓包全部分叉。
 *
 * <p>{@code allowedOriginPatterns} 默认 {@code *}：omlox 客户端多数不是浏览器，
 * 根本没有 {@code Origin} 头，Spring 的默认同源检查会把它们全部拒掉（403 握手失败）。
 * 浏览器侧的来源控制由网关的统一 CORS 负责。
 */
@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final SocketHandler socketHandler;
    private final StreamProperties properties;

    public WebSocketConfig(SocketHandler socketHandler, StreamProperties properties) {
        this.socketHandler = socketHandler;
        this.properties = properties;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(socketHandler, ApiPaths.WS_SOCKET)
                .setAllowedOriginPatterns(properties.allowedOrigins().toArray(String[]::new));
    }

    /**
     * 容器级缓冲上限。
     *
     * <p>默认 8KB 对出站帧不够：一次推送可能带几十条位置（每个订阅一帧，一帧里也可能
     * 是批量）。超限的表现是连接被容器直接关掉，日志里只有一句
     * {@code The decoded text message was too big}，排查起来完全不指向"payload 太大"。
     */
    @Bean
    public ServletServerContainerFactoryBean webSocketContainer() {
        ServletServerContainerFactoryBean container = new ServletServerContainerFactoryBean();
        container.setMaxTextMessageBufferSize(properties.maxTextMessageBytes());
        container.setMaxBinaryMessageBufferSize(properties.maxTextMessageBytes());
        return container;
    }
}
