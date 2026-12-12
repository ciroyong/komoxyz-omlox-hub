package com.komoxyz.hub.stream;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 实时推送服务入口。
 *
 * <p>两条出站通道：WebSocket（{@code /api/v1/ws/socket}，omlox socket API）与
 * MQTT（经 EMQX 发布）。服务端按订阅关系过滤，并按订阅要求的 CRS 投影坐标。
 *
 * <p>{@code @EnableScheduling} 只为一件事：给活着的 WS 会话发 ping 帧。
 * 没有它，中间代理会按自己的空闲超时单方面断链，而客户端和服务端都以为连接还在。
 */
@SpringBootApplication
@EnableScheduling
public class StreamApplication {

    public static void main(String[] args) {
        SpringApplication.run(StreamApplication.class, args);
    }
}
