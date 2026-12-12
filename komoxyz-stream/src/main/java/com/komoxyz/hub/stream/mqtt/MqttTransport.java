package com.komoxyz.hub.stream.mqtt;

/**
 * MQTT 出站的最小抽象。
 *
 * <p>存在的唯一理由是<b>可测</b>：主题拼装与"一次位置发两条（local + epsg4326）"
 * 是这一层最容易错的地方，而验证它不应该需要一个真的 EMQX。
 * 单测注入一个记录器，就能对主题逐字断言。
 */
public interface MqttTransport {

    void publish(String topic, String payload, int qos);
}
