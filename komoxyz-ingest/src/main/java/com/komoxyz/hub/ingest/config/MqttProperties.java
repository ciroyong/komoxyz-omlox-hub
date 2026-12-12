package com.komoxyz.hub.ingest.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * MQTT 上行通道参数。
 *
 * @param enabled      本地无 EMQX 时可关掉，避免启动期不断重连刷日志
 * @param brokerUrl    tcp://host:1883
 * @param clientId     同一 broker 上必须唯一，多实例部署要各自带后缀
 * @param inboundTopic omlox 规范的 {@code omlox/json/location_updates/pub/{provider_id}}，
 *                     订阅时用 {@code +} 通配最后一层
 * @param qos          1 = 至少一次；重投靠管线第 3 步的幂等兜底，不追求 exactly-once
 */
@ConfigurationProperties(prefix = "komoxyz.mqtt")
public record MqttProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("tcp://localhost:1883") String brokerUrl,
        @DefaultValue("komoxyz-ingest") String clientId,
        @DefaultValue("omlox/json/location_updates/pub/+") String inboundTopic,
        @DefaultValue("1") int qos) {
}
