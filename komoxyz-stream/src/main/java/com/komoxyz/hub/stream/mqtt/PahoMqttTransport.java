package com.komoxyz.hub.stream.mqtt;

import com.komoxyz.hub.stream.config.MqttProperties;
import com.komoxyz.hub.stream.config.StreamProperties;

import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;

import java.nio.charset.StandardCharsets;

/**
 * EMQX 出站连接（Paho 同步客户端，单例复用）。
 *
 * <p>四个必须写对的点：
 * <ol>
 *   <li><b>client id 必须带实例后缀</b>：同一 broker 上两个客户端用同一个 id 会互相踢下线，
 *       现场只表现为"两个实例轮流断线"，日志里没有一句指向 id 冲突。</li>
 *   <li><b>懒连接</b>：启动期连不上不应该让整个服务起不来 —— WS 通道跟 MQTT 没有依赖关系，
 *       本地没起 EMQX 时 WS 也要能用。</li>
 *   <li><b>发布失败只记日志，不抛</b>：这里已经在"推送"路径上，抛出去会让 RocketMQ 重投
 *       整条位置消息 —— 而 WS 那边已经推过了，重投只会造成重复推送加丢不掉的重试。</li>
 *   <li><b>并发发布由 Paho 自己保证</b>：{@code MqttClient.publish} 是线程安全的，
 *       不要在外面加锁把三个消费线程串起来；但并发数超过 {@code maxInflight} 时 Paho 会
 *       直接抛 “too many publishes in progress” 并丢消息，所以必须把它调到覆盖消费线程数。</li>
 * </ol>
 */
@Component
@ConditionalOnProperty(prefix = "komoxyz.mqtt", name = "enabled", havingValue = "true", matchIfMissing = true)
public class PahoMqttTransport implements MqttTransport {

    private static final Logger log = LoggerFactory.getLogger(PahoMqttTransport.class);

    private final MqttProperties properties;
    private final String clientId;
    private final Object connectLock = new Object();

    private volatile MqttClient client;

    public PahoMqttTransport(MqttProperties properties, StreamProperties streamProperties) {
        this.properties = properties;
        this.clientId = properties.clientId() + "-" + streamProperties.instanceSuffix();
    }

    @Override
    public void publish(String topic, String payload, int qos) {
        try {
            MqttClient connected = connected();
            MqttMessage message = new MqttMessage(payload.getBytes(StandardCharsets.UTF_8));
            message.setQos(qos);
            // 不保留：位置是时序数据，重连的新订阅者不应该拿到几分钟前的最后一帧
            message.setRetained(false);
            connected.publish(topic, message);
        } catch (MqttException e) {
            // 掉线时 Paho 的 automaticReconnect 会自己重连，这里只记录，不中断消费线程
            log.error("failed to publish to {} (client={}): {}", topic, clientId, e.getMessage());
        } catch (RuntimeException e) {
            log.error("unexpected failure publishing to {}: {}", topic, e.getMessage(), e);
        }
    }

    private MqttClient connected() throws MqttException {
        MqttClient current = client;
        if (current != null && current.isConnected()) {
            return current;
        }
        synchronized (connectLock) {
            if (client == null) {
                client = new MqttClient(properties.brokerUrl(), clientId, new MemoryPersistence());
            }
            if (!client.isConnected()) {
                client.connect(connectOptions());
                log.info("mqtt connected: broker={}, clientId={}", properties.brokerUrl(), clientId);
            }
            return client;
        }
    }

    private MqttConnectOptions connectOptions() {
        MqttConnectOptions options = new MqttConnectOptions();
        options.setAutomaticReconnect(true);
        // 出站侧不订阅任何主题：broker 上没有需要保留的会话状态，
        // 留一份离线会话只会让 broker 堆积发不出去的消息
        options.setCleanSession(true);
        options.setConnectionTimeout(10);
        options.setKeepAliveInterval(30);
        options.setServerURIs(new String[]{properties.brokerUrl()});
        // 默认 10 太小：位置/围栏/碰撞三个消费组同时发 QoS1 时，多出来的直接抛 32202 丢消息
        options.setMaxInflight(properties.maxInflight());
        return options;
    }

    @PreDestroy
    public void shutdown() {
        MqttClient current = client;
        if (current == null) {
            return;
        }
        try {
            if (current.isConnected()) {
                current.disconnect(1_000);
            }
            current.close();
        } catch (MqttException e) {
            log.debug("failed to close mqtt client {}: {}", clientId, e.getMessage());
        }
    }
}
