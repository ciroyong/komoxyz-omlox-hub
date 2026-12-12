package com.komoxyz.hub.ops.repository;

import com.fasterxml.jackson.databind.JsonNode;
import com.komoxyz.hub.ops.config.OpsProperties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 汇总所有 stream 实例的 WebSocket 指标。
 *
 * <p>订阅表在每个 stream 实例的<b>内存</b>里（stream 刻意不接 Redis，见其 pom 注释），
 * 所以运维面拿不到一个全局计数器。stream 已经用 Micrometer 暴露了两条 gauge
 * （{@code hub.stream.sessions} / {@code hub.stream.subscriptions}），这里通过
 * Nacos 找到全部实例，逐个读 actuator 求和——这正是设计 §9 说的"各实例暴露一个内部端点"。
 *
 * <p>单个实例不可达时<b>只跳过该实例</b>并记 WARN：一个 stream 实例挂了，不应该让
 * {@code /health/ws} 整体 500。没有实例时返回 0，而不是报错。
 */
@Component
public class WsStatsRepository {

    private static final String SESSIONS_METRIC = "hub.stream.sessions";
    private static final String SUBSCRIPTIONS_METRIC = "hub.stream.subscriptions";

    private static final Logger log = LoggerFactory.getLogger(WsStatsRepository.class);

    private final DiscoveryClient discovery;
    private final RestClient restClient;
    private final OpsProperties properties;

    public WsStatsRepository(DiscoveryClient discovery, RestClient wsMetricsRestClient, OpsProperties properties) {
        this.discovery = discovery;
        this.restClient = wsMetricsRestClient;
        this.properties = properties;
    }

    public WsCounts aggregate() {
        long clients = 0;
        long subscribers = 0;
        int reachable = 0;
        for (ServiceInstance instance : discovery.getInstances(properties.streamServiceId())) {
            long sessions = metric(instance, SESSIONS_METRIC);
            long subscriptions = metric(instance, SUBSCRIPTIONS_METRIC);
            if (sessions < 0 || subscriptions < 0) {
                continue;
            }
            clients += sessions;
            subscribers += subscriptions;
            reachable++;
        }
        if (reachable > 0) {
            log.debug("aggregated ws metrics over {} stream instance(s): sessions={}, subscriptions={}",
                    reachable, clients, subscribers);
        }
        return new WsCounts(clients, subscribers);
    }

    /**
     * 读一条 gauge；返回 -1 表示该实例不可达或指标缺失（调用方据此跳过整个实例）。
     *
     * <p>用 -1 而不是 0 作失败标记：0 是合法值（"没有会话"），失败必须能区分。
     */
    private long metric(ServiceInstance instance, String metricName) {
        String url = instance.getUri().resolve("/actuator/metrics/" + metricName).toString();
        try {
            JsonNode body = restClient.get().uri(url).retrieve().body(JsonNode.class);
            if (body == null) {
                return -1;
            }
            for (JsonNode measurement : body.path("measurements")) {
                if ("VALUE".equals(measurement.path("statistic").asText())) {
                    return (long) measurement.path("value").asDouble();
                }
            }
            return -1;
        } catch (RuntimeException e) {
            log.warn("cannot read {} from stream instance {}: {}", metricName, url, e.getMessage());
            return -1;
        }
    }

    /** clients = 会话数，subscribers = 订阅总数。 */
    public record WsCounts(long clients, long subscribers) {
    }
}
