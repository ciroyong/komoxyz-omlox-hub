package com.komoxyz.hub.gateway.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.gateway.config.RateLimitProperties;
import com.komoxyz.hub.gateway.ratelimit.TokenBucket;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 限流 filter 的四条分支：放行、429、Redis 故障降级放行、非业务路径不限。
 *
 * <p>{@link TokenBucket} 用 mock：这里验证的是"拿到 true/false/error 之后怎么做"，
 * 令牌桶本身的 Lua 由真机冒烟（Redis 真实令牌桶）覆盖。
 */
class RateLimitGlobalFilterTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final RateLimitProperties enabled = new RateLimitProperties(true, 100, 200);

    @Test
    void allowedRequestGoesDownstreamAndIsKeyedByTenant() {
        TokenBucket bucket = mock(TokenBucket.class);
        when(bucket.tryConsume("tenant:acme")).thenReturn(Mono.just(true));
        ServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest
                .get("/api/v1/zones")
                .header(IdentityHeaderFilter.TENANT_HEADER, "acme")
                .build());

        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();
        filter(bucket).filter(exchange, capture(downstream)).block();

        assertNotNull(downstream.get());
        verify(bucket).tryConsume("tenant:acme");
    }

    @Test
    void overLimitRequestIsRejectedWith429() {
        TokenBucket bucket = mock(TokenBucket.class);
        when(bucket.tryConsume(anyString())).thenReturn(Mono.just(false));
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest
                .get("/api/v1/zones")
                .header(IdentityHeaderFilter.TENANT_HEADER, "acme")
                .build());

        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();
        filter(bucket).filter(exchange, capture(downstream)).block();

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, exchange.getResponse().getStatusCode());
        assertEquals("1", exchange.getResponse().getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
        assertTrue(exchange.getResponse().getBodyAsString().block().contains("\"code\":429"));
        assertEquals(null, downstream.get());
    }

    @Test
    void redisFailureFailsOpenInsteadOf503() {
        TokenBucket bucket = mock(TokenBucket.class);
        when(bucket.tryConsume(anyString()))
                .thenReturn(Mono.error(new IllegalStateException("redis down")));
        ServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/zones").build());

        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();
        filter(bucket).filter(exchange, capture(downstream)).block();

        assertNotNull(downstream.get());
        assertEquals(null, exchange.getResponse().getStatusCode());
    }

    @Test
    void actuatorPathIsNotRateLimited() {
        TokenBucket bucket = mock(TokenBucket.class);
        ServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/actuator/health").build());

        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();
        filter(bucket).filter(exchange, capture(downstream)).block();

        assertNotNull(downstream.get());
        verifyNoInteractions(bucket);
    }

    @Test
    void disabledRateLimitNeverTouchesRedis() {
        TokenBucket bucket = mock(TokenBucket.class);
        ServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/zones").build());

        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();
        new RateLimitGlobalFilter(bucket, new RateLimitProperties(false, 100, 200), mapper)
                .filter(exchange, capture(downstream)).block();

        assertNotNull(downstream.get());
        verify(bucket, never()).tryConsume(anyString());
    }

    @Test
    void anonymousRequestIsKeyedByClientIp() {
        TokenBucket bucket = mock(TokenBucket.class);
        when(bucket.tryConsume("ip:203.0.113.7")).thenReturn(Mono.just(true));
        ServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest
                .get("/api/v1/health")
                .remoteAddress(new java.net.InetSocketAddress("203.0.113.7", 5000))
                .build());

        filter(bucket).filter(exchange, capture(new AtomicReference<>())).block();

        verify(bucket).tryConsume("ip:203.0.113.7");
    }

    @Test
    void emptyBucketResultIsTreatedAsAllowed() {
        TokenBucket bucket = mock(TokenBucket.class);
        when(bucket.tryConsume(anyString())).thenReturn(Mono.empty());
        ServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/zones").build());

        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();
        filter(bucket).filter(exchange, capture(downstream)).block();

        assertNotNull(downstream.get());
        assertFalse(exchange.getResponse().getStatusCode() != null
                && exchange.getResponse().getStatusCode() == HttpStatus.TOO_MANY_REQUESTS);
    }

    private RateLimitGlobalFilter filter(TokenBucket bucket) {
        return new RateLimitGlobalFilter(bucket, enabled, mapper);
    }

    private static org.springframework.cloud.gateway.filter.GatewayFilterChain capture(
            AtomicReference<ServerWebExchange> downstream) {
        return exchange -> {
            downstream.set(exchange);
            return Mono.empty();
        };
    }
}
