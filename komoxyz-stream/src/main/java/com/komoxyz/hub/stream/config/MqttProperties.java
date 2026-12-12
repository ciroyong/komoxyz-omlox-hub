package com.komoxyz.hub.stream.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * MQTT 出站通道参数。
 *
 * <p>{@code clientId} 只是前缀，实际连接用 {@code clientId-instanceId}：
 * 同一个 broker 上两个客户端用同一个 id 会互相踢下线（MQTT 3.1.1 的规定），
 * 现场表现为"两个实例轮流断线"，日志里只有一句 connection lost。
 *
 * <p>{@code cleanSession=true}：出站侧不订阅任何主题，broker 侧没有需要保留的会话状态，
 * 重连后从零开始发；保留订阅状态反而会让 broker 堆积离线的 QoS1 消息。
 *
 * @param enabled   本地无 EMQX 时可关掉，避免启动期不断重连刷日志
 * @param brokerUrl {@code tcp://host:1883}
 * @param clientId  客户端 id 前缀
 * @param qos       1 = 至少一次
 * @param maxInflight 同时在途的 QoS1 发布上限：Paho 默认 10，超过时直接抛
 *                    “too many publishes in progress” 并丢消息。消费线程数（含围栏/碰撞）
 *                    都比 10 多，启动补历史消息时会成片失败
 */
@ConfigurationProperties(prefix = "komoxyz.mqtt")
public record MqttProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("tcp://localhost:1883") String brokerUrl,
        @DefaultValue("komoxyz-stream") String clientId,
        @DefaultValue("1") int qos,
        @DefaultValue("64") int maxInflight) {
}
