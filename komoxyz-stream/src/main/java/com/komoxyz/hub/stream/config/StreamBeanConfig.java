package com.komoxyz.hub.stream.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.crs.CrsWhitelist;
import com.komoxyz.hub.common.crs.DefaultCrsService;
import com.komoxyz.hub.stream.api.SocketHandler;
import com.komoxyz.hub.stream.domain.CrsProjector;
import com.komoxyz.hub.stream.domain.SessionSink;
import com.komoxyz.hub.stream.domain.SubscriptionRegistry;
import com.komoxyz.hub.stream.domain.ZoneResolver;
import com.komoxyz.hub.stream.mqtt.MqttPublisher;
import com.komoxyz.hub.stream.mqtt.MqttTransport;
import com.komoxyz.hub.stream.repository.MongoAnchorLookup;
import com.komoxyz.hub.stream.repository.ZoneSnapshotRepository;
import com.komoxyz.hub.stream.service.BroadcastService;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.binder.MeterBinder;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * 装配点。
 *
 * <p>订阅表、投影器、广播编排刻意<b>不加</b> {@code @Component}：它们是"有状态但无 IO"的
 * 纯对象，注册成 bean 只是为了注入；单测里 {@code new} 一个就能跑完整条广播链路，
 * 不需要 Spring 上下文、不需要 Mongo、不需要 EMQX。
 *
 * <p>{@link DefaultCrsService} 按<b>具体类型</b>注册而不是 {@code CrsService}：
 * zone 变更时要调 {@code invalidate()} 清仿射缓存，那个方法不在接口上。
 */
@Configuration
@EnableConfigurationProperties({StreamProperties.class, MqttProperties.class})
public class StreamBeanConfig {

    @Bean
    public Clock clock() {
        // UTC：所有时间戳都是瞬时，本地时区不参与任何判断
        return Clock.systemUTC();
    }

    @Bean
    public CrsWhitelist crsWhitelist() {
        // 与 ingest/entity 用同一份白名单：投影放行的 CRS 必须全站一致，
        // 否则"ingest 能收的 CRS"到 stream 就变成投不出去
        return CrsWhitelist.defaults();
    }

    @Bean
    public DefaultCrsService crsService(CrsWhitelist whitelist, MongoAnchorLookup anchors) {
        return new DefaultCrsService(whitelist, anchors);
    }

    @Bean
    public SubscriptionRegistry subscriptionRegistry(Clock clock) {
        return new SubscriptionRegistry(clock);
    }

    @Bean
    public ZoneResolver zoneResolver(ZoneSnapshotRepository zones) {
        return new ZoneResolver(zones);
    }

    @Bean
    public CrsProjector crsProjector(DefaultCrsService crsService, ZoneResolver zoneResolver, ObjectMapper mapper) {
        return new CrsProjector(crsService, zoneResolver, mapper);
    }

    /**
     * MQTT 关闭（{@code komoxyz.mqtt.enabled=false}）时 transport 不存在：
     * 把 {@code null} 传给发布器，它自己会挂起发布路径并只记一条日志。
     * 不在这里造一个空实现，是因为"关掉了"和"发了但没人收"必须能区分。
     */
    @Bean
    public MqttPublisher mqttPublisher(ObjectProvider<MqttTransport> transport,
                                       CrsProjector projector, ObjectMapper mapper, MqttProperties mqttProperties) {
        return new MqttPublisher(transport.getIfAvailable(), projector, mapper, mqttProperties);
    }

    @Bean
    public BroadcastService broadcastService(SubscriptionRegistry registry, CrsProjector projector, SessionSink sink) {
        return new BroadcastService(registry, projector, sink);
    }

    /**
     * 订阅数 / 会话数：{@code /health/ws} 要的"本实例当前有多少订阅、多少连接"从这里读，
     * 不要让运维面去猜或去扫内存。
     */
    @Bean
    public MeterBinder streamMetrics(SubscriptionRegistry subscriptions, SocketHandler socketHandler) {
        return registry -> {
            Gauge.builder("hub.stream.subscriptions", subscriptions, SubscriptionRegistry::size)
                    .description("subscriptions held by this stream instance")
                    .register(registry);
            Gauge.builder("hub.stream.sessions", socketHandler, SocketHandler::sessionCount)
                    .description("open websocket sessions on this stream instance")
                    .register(registry);
        };
    }
}
