package com.komoxyz.hub.gateway.filter;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * {@code /deephub/v1|v2} → {@code /api/v1} 的别名改写。
 */
class CompatPathWebFilterTest {

    private final CompatPathWebFilter filter = new CompatPathWebFilter();

    @Test
    void rewritesV1Alias() {
        assertEquals("/api/v1/zones", forwardedPath("/deephub/v1/zones"));
    }

    @Test
    void rewritesV2WebSocketAlias() {
        assertEquals("/api/v1/ws/socket", forwardedPath("/deephub/v2/ws/socket"));
    }

    @Test
    void leavesCanonicalPathUntouched() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/zones").build());
        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();

        filter.filter(exchange, capture(downstream)).block();

        assertSame(exchange, downstream.get());
    }

    @Test
    void leavesUnknownPrefixUntouched() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/deephub/v3/zones").build());
        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();

        filter.filter(exchange, capture(downstream)).block();

        assertSame(exchange, downstream.get());
    }

    private static String forwardedPath(String path) {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get(path).build());
        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();
        new CompatPathWebFilter().filter(exchange, capture(downstream)).block();
        return downstream.get().getRequest().getURI().getRawPath();
    }

    private static org.springframework.web.server.WebFilterChain capture(
            AtomicReference<ServerWebExchange> downstream) {
        return exchange -> {
            downstream.set(exchange);
            return Mono.empty();
        };
    }
}
