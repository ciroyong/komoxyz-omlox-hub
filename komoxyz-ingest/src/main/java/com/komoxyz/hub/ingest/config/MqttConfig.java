package com.komoxyz.hub.ingest.config;

import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.integration.channel.DirectChannel;
import org.springframework.integration.mqtt.core.DefaultMqttPahoClientFactory;
import org.springframework.integration.mqtt.core.MqttPahoClientFactory;
import org.springframework.integration.mqtt.inbound.MqttPahoMessageDrivenChannelAdapter;
import org.springframework.integration.mqtt.support.DefaultPahoMessageConverter;
import org.springframework.messaging.MessageChannel;

/**
 * MQTT 上行通道（EMQX）。
 *
 * <p>用 {@link MqttPahoMessageDrivenChannelAdapter} 而不是自己写 Paho 回调：
 * 断线重连、重投、QoS 都由适配器处理，业务侧只看到一个 {@code MessageChannel}。
 *
 * <p>{@code cleanSession=false}：设备侧 QoS1 发布后断网，重连时要让 broker 补投
 * 会话里未确认的消息。用 cleanSession=true 会静默丢一个窗口的位置 —— 而且丢的是
 * "断网期间"的数据，正是最需要的那段。
 */
@Configuration
@ConditionalOnProperty(prefix = "komoxyz.mqtt", name = "enabled", havingValue = "true", matchIfMissing = true)
public class MqttConfig {

    /** 监听器用 {@code @ServiceActivator(inputChannel = MqttConfig.INBOUND_CHANNEL)} 订阅。 */
    public static final String INBOUND_CHANNEL = "mqttInboundChannel";

    private static final int COMPLETION_TIMEOUT_MILLIS = 5_000;

    @Bean
    public MqttPahoClientFactory mqttClientFactory() {
        MqttConnectOptions options = new MqttConnectOptions();
        options.setCleanSession(false);
        options.setAutomaticReconnect(true);
        options.setConnectionTimeout(10);
        options.setKeepAliveInterval(30);
        DefaultMqttPahoClientFactory factory = new DefaultMqttPahoClientFactory();
        factory.setConnectionOptions(options);
        return factory;
    }

    @Bean
    public MessageChannel mqttInboundChannel() {
        // DirectChannel：监听线程同步处理。管线本身是毫秒级的（缓存命中 + 一次 Redis + 一次 MQ），
        // 不想引入线程池，因为并发顺序一旦打乱，幂等判定的"先后"就失去意义。
        return new DirectChannel();
    }

    @Bean
    public MqttPahoMessageDrivenChannelAdapter mqttInboundAdapter(MqttProperties properties,
                                                                  MqttPahoClientFactory mqttClientFactory) {
        // url 必须显式传给适配器：只传 factory 时 connect() 会 Assert.state(url != null ||
        // options.getServerURIs() != null) 失败，而该异常被 catch 后走 automaticReconnect 分支，
        // 在 client 仍为 null 上调用 reconnect()，最终只剩一句误导性的 NPE。
        MqttPahoMessageDrivenChannelAdapter adapter = new MqttPahoMessageDrivenChannelAdapter(
                properties.brokerUrl(), properties.clientId() + "-in", mqttClientFactory, properties.inboundTopic());
        adapter.setQos(properties.qos());
        adapter.setCompletionTimeout(COMPLETION_TIMEOUT_MILLIS);
        adapter.setConverter(new DefaultPahoMessageConverter());
        adapter.setOutputChannelName(INBOUND_CHANNEL);
        return adapter;
    }
}
