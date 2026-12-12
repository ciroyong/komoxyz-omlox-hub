package com.komoxyz.hub.ingest.channel.mqtt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.location.Location;
import com.komoxyz.hub.ingest.config.MqttConfig;
import com.komoxyz.hub.ingest.domain.IngestSource;
import com.komoxyz.hub.ingest.domain.LocationPipeline;
import com.komoxyz.hub.ingest.support.DeadLetterPublisher;
import com.komoxyz.hub.ingest.support.NormalizedLocationMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.integration.annotation.ServiceActivator;
import org.springframework.integration.mqtt.support.MqttHeaders;
import org.springframework.messaging.Message;
import org.springframework.stereotype.Component;

/**
 * 订阅 {@code omlox/json/location_updates/pub/{provider_id}}（QoS 1）。
 *
 * <p>provider_id 有两个来源：主题路径与 body。规范允许两者都在，
 * <b>以 body 为准</b>（它是设备自己声明的身份），不一致时打 WARN ——
 * 覆盖掉就是静默把位置记到别人名下，是排障里最难查的一类问题。
 *
 * <p><b>任何异常都不能冒泡到监听线程</b>：适配器会把异常当成"处理失败"，
 * 在 QoS1 下触发 broker 重投同一条坏消息，形成死循环（每轮都失败、每轮都不 ack），
 * 把整个上行通道堵死。处理不了的一律进 {@code hub_dlq}。
 */
@Component
@ConditionalOnProperty(prefix = "komoxyz.mqtt", name = "enabled", havingValue = "true", matchIfMissing = true)
public class MqttLocationListener {

    private static final Logger log = LoggerFactory.getLogger(MqttLocationListener.class);

    private final LocationPipeline pipeline;
    private final NormalizedLocationMapper messages;
    private final DeadLetterPublisher deadLetters;
    private final ObjectMapper mapper;

    public MqttLocationListener(LocationPipeline pipeline, NormalizedLocationMapper messages,
                                DeadLetterPublisher deadLetters, ObjectMapper mapper) {
        this.pipeline = pipeline;
        this.messages = messages;
        this.deadLetters = deadLetters;
        this.mapper = mapper;
    }

    @ServiceActivator(inputChannel = MqttConfig.INBOUND_CHANNEL)
    public void handle(Message<?> message) {
        String topic = String.valueOf(message.getHeaders().get(MqttHeaders.RECEIVED_TOPIC));
        String payload = String.valueOf(message.getPayload());
        try {
            Location location = mapper.readValue(payload, Location.class);
            Location bound = withTopicProvider(location, topic);
            pipeline.process(bound, IngestSource.MQTT);
        } catch (HubException e) {
            if (e.status() >= 500) {
                // 投递失败时 RocketLocationPublisher 已经写过 DLQ 并抛了 503，这里再写一次是重复
                log.error("mqtt location from {} could not be delivered: {}", topic, e.getMessage());
                return;
            }
            log.warn("rejecting mqtt location from {}: {}", topic, e.getMessage());
            deadLetters.publish("mqtt-location-rejected", payload, e.getMessage());
        } catch (Exception e) {
            log.error("failed to handle mqtt location from {}: {}", topic, e.getMessage(), e);
            deadLetters.publish("mqtt-location-failed", payload, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    /**
     * 主题最后一段是 provider_id；body 里有值就以 body 为准。
     */
    private Location withTopicProvider(Location location, String topic) {
        String fromTopic = providerIdOf(topic);
        if (location.providerId() == null || location.providerId().isBlank()) {
            if (fromTopic == null) {
                throw HubException.badRequest("provider_id missing in both topic and body");
            }
            return messages.withProviderId(location, fromTopic);
        }
        if (fromTopic != null && !fromTopic.equals(location.providerId())) {
            log.warn("provider_id mismatch on topic {}: body says {}, topic says {}, using body",
                    topic, location.providerId(), fromTopic);
        }
        return location;
    }

    private static String providerIdOf(String topic) {
        if (topic == null || topic.isBlank()) {
            return null;
        }
        int slash = topic.lastIndexOf('/');
        String last = slash < 0 ? topic : topic.substring(slash + 1);
        return last.isBlank() || "+".equals(last) ? null : last;
    }
}
