package com.komoxyz.hub.gateway.filter;

import com.komoxyz.hub.common.api.ApiPaths;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * omlox 兼容别名改写：{@code /deephub/v1/**}、{@code /deephub/v2/**} → {@code /api/v1/**}。
 *
 * <p><b>为什么用 {@link WebFilter} 而不是 {@code GlobalFilter}：</b>
 * GlobalFilter 在 {@code RoutePredicateHandlerMapping} 匹配路由<b>之后</b>才执行，
 * 那时 predicate 已经因为路径不匹配而 404 了，改也来不及。WebFilter 位于 HandlerMapping 之前。
 *
 * <p>这样做的好处：路由表里只写 {@code /api/v1} 一套前缀，不需要为每个业务组
 * 再复制两份 {@code /deephub/v1}、{@code /deephub/v2} 的 predicate。
 */
@Component
public class CompatPathWebFilter implements WebFilter, Ordered {

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String path = exchange.getRequest().getURI().getRawPath();
        String canonical = toCanonical(path);
        if (canonical == null) {
            return chain.filter(exchange);
        }
        ServerHttpRequest mutated = exchange.getRequest().mutate().path(canonical).build();
        return chain.filter(exchange.mutate().request(mutated).build());
    }

    /**
     * @return 规范化后的路径；不是兼容前缀则返回 {@code null}（表示无需改写）
     */
    private String toCanonical(String path) {
        for (String prefix : ApiPaths.COMPAT_PREFIXES) {
            if (path.equals(prefix) || path.startsWith(prefix + "/")) {
                String rest = path.substring(prefix.length());
                return ApiPaths.BASE + rest;
            }
        }
        return null;
    }

    /**
     * 必须早于 Gateway 的 RoutePredicateHandlerMapping（order = 1）。
     * 写成 HIGHEST_PRECEDENCE 是为了将来有人加前置鉴权 filter 时，它也跑在路径规范化之后。
     */
    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
