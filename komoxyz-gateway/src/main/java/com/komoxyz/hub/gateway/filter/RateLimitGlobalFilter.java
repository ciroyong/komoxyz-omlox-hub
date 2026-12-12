package com.komoxyz.hub.gateway.filter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.api.ApiPaths;
import com.komoxyz.hub.common.error.HubError;
import com.komoxyz.hub.gateway.config.RateLimitProperties;
import com.komoxyz.hub.gateway.ratelimit.TokenBucket;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

/**
 * {@code /api/v1/**} 的按租户（缺失时按客户端 IP）令牌桶限流，超限 429。
 *
 * <p><b>不用自带 {@code RequestRateLimiter} 的原因：</b>它的 Redis 异常直接变成 500，
 * 违反「限流组件故障必须降级放行」的约束。这里用 {@link TokenBucket} + 显式
 * {@code onErrorResume} 控制失败语义。
 *
 * <p>身份头由 {@link IdentityHeaderFilter} 在 WebFilter 阶段写入，GlobalFilter 在路由
 * 匹配之后执行，因此拿到的 {@code X-Tenant} 是<b>验签过的</b>值，客户端伪造无效
 * （匿名请求没有该头，退化为按 IP）。
 *
 * <p>顺序放在 body 缓存之后、路由转发之前：拒绝时直接写 429，不再进入下游过滤器。
 */
@Component
public class RateLimitGlobalFilter implements GlobalFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(RateLimitGlobalFilter.class);

    private static final String TENANT_KEY_PREFIX = "tenant:";
    private static final String IP_KEY_PREFIX = "ip:";

    private final TokenBucket bucket;
    private final RateLimitProperties properties;
    private final ObjectMapper mapper;

    public RateLimitGlobalFilter(TokenBucket bucket, RateLimitProperties properties, ObjectMapper mapper) {
        this.bucket = bucket;
        this.properties = properties;
        this.mapper = mapper;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (!properties.enabled() || !limited(exchange.getRequest())) {
            return chain.filter(exchange);
        }
        String key = bucketKey(exchange.getRequest());
        log.debug("rate limit check key={} path={}", key, exchange.getRequest().getURI().getRawPath());
        return bucket.tryConsume(key)
                .defaultIfEmpty(true)
                .onErrorResume(error -> {
                    // fail-open：Redis 挂了宁可放开限流，也不能让全站 503
                    log.warn("rate limiter unavailable ({}); failing open for {}", error.toString(), key);
                    return Mono.just(true);
                })
                .flatMap(allowed -> {
                    log.debug("rate limit key={} allowed={}", key, allowed);
                    return Boolean.TRUE.equals(allowed) ? chain.filter(exchange) : reject(exchange);
                });
    }

    /** 只限业务前缀；/actuator/** 是探活与运维入口，不能被限流误伤。 */
    private boolean limited(ServerHttpRequest request) {
        String path = request.getURI().getRawPath();
        return path.equals(ApiPaths.BASE) || path.startsWith(ApiPaths.BASE + "/");
    }

    private String bucketKey(ServerHttpRequest request) {
        String tenant = request.getHeaders().getFirst(IdentityHeaderFilter.TENANT_HEADER);
        if (tenant != null && !tenant.isBlank()) {
            return TENANT_KEY_PREFIX + tenant;
        }
        InetSocketAddress remote = request.getRemoteAddress();
        if (remote == null || remote.getAddress() == null) {
            return IP_KEY_PREFIX + "unknown";
        }
        return IP_KEY_PREFIX + remote.getAddress().getHostAddress();
    }

    private Mono<Void> reject(ServerWebExchange exchange) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        // 令牌按秒补充，1 秒后重试至少能拿到新令牌
        response.getHeaders().set(HttpHeaders.RETRY_AFTER, "1");
        response.getHeaders().set("X-RateLimit-Replenish-Rate", Integer.toString(properties.replenishRate()));
        response.getHeaders().set("X-RateLimit-Burst-Capacity", Integer.toString(properties.burstCapacity()));
        HubError error = HubError.of(HttpStatus.TOO_MANY_REQUESTS.value(),
                "rate limit exceeded: " + properties.replenishRate() + " req/s, burst "
                        + properties.burstCapacity());
        return response.writeWith(Mono.just(response.bufferFactory().wrap(serialize(error))));
    }

    private byte[] serialize(HubError error) {
        try {
            return mapper.writeValueAsBytes(error);
        } catch (JsonProcessingException e) {
            return ("{\"type\":\"Too Many Requests\",\"code\":429,"
                    + "\"message\":\"rate limit exceeded\"}").getBytes(StandardCharsets.UTF_8);
        }
    }

    @Override
    public int getOrder() {
        // 早于 NettyWriteResponseFilter(-1) 与所有路由过滤器；晚于 AdaptCachedBodyGlobalFilter
        return Ordered.HIGHEST_PRECEDENCE + 2000;
    }
}
