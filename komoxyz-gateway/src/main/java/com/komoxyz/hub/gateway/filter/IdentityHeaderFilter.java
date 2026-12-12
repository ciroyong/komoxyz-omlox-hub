package com.komoxyz.hub.gateway.filter;

import org.springframework.boot.autoconfigure.security.SecurityProperties;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;

import reactor.core.publisher.Mono;

import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 把已验签的身份注入下游请求头：{@code X-Subject} / {@code X-Role}。
 *
 * <p><b>红线：先剥离客户端自带的同名头。</b>这两个头是内部契约，业务模块只读头、
 * 不再解 token；若网关不剥离，任何客户端带一个 {@code X-Subject: admin} 就能免 token 冒充。
 * 剥离发生在同一次 {@code mutate()} 里，不存在"先转发后覆盖"的窗口。
 *
 * <p>单租户部署：本过滤器不再注入租户头，并且把客户端自带的租户头一并剥掉 ——
 * 下游没有任何租户分支，留着它只会被误当成隔离依据。
 *
 * <p>为什么 order 是 {@code SecurityProperties.DEFAULT_FILTER_ORDER + 10}：
 * {@code ReactiveSecurityContextHolder} 里的 context 由 Security 的 WebFilter 写入，
 * 比它早跑只会拿到空 context（所有请求都当匿名）；比它晚 10 位即可，又仍早于
 * 路由匹配（{@code RoutePredicateHandlerMapping}，order = 1）。
 */
@Component
public class IdentityHeaderFilter implements WebFilter, Ordered {

    public static final String SUBJECT_HEADER = "X-Subject";
    public static final String ROLE_HEADER = "X-Role";

    private static final List<String> ROLE_CLAIMS = List.of("roles", "role", "groups");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return ReactiveSecurityContextHolder.getContext()
                .map(SecurityContext::getAuthentication)
                .filter(this::isIdentity)
                .map(authentication -> withIdentity(exchange, authentication))
                .defaultIfEmpty(stripClientHeaders(exchange))
                .flatMap(chain::filter);
    }

    private boolean isIdentity(Authentication authentication) {
        return authentication != null
                && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken);
    }

    /**
     * 认证通过：覆盖式写入（{@link ServerHttpRequest.Builder#headers} 先删后加）。
     */
    private ServerWebExchange withIdentity(ServerWebExchange exchange, Authentication authentication) {
        String subject = authentication.getName();
        String role = role(authentication);
        ServerHttpRequest mutated = exchange.getRequest().mutate()
                .headers(headers -> {
                    stripClientIdentityHeaders(headers);
                    headers.set(SUBJECT_HEADER, subject);
                    if (StringUtils.hasText(role)) {
                        headers.set(ROLE_HEADER, role);
                    }
                })
                .build();
        return exchange.mutate().request(mutated).build();
    }

    /**
     * 匿名请求（白名单路径）：只剥离，不注入。
     *
     * <p>即使这条请求不会到达业务模块（如 /actuator/health），也统一剥——否则
     * "白名单"就成了伪造身份头的旁路。
     */
    private ServerWebExchange stripClientHeaders(ServerWebExchange exchange) {
        ServerHttpRequest mutated = exchange.getRequest().mutate()
                .headers(IdentityHeaderFilter::stripClientIdentityHeaders)
                .build();
        return exchange.mutate().request(mutated).build();
    }

    /**
     * 客户端自带的身份头一律不信。租户头一并删掉：单租户部署下它不是隔离依据，
     * 放下去只会让下游误用。
     */
    private static void stripClientIdentityHeaders(HttpHeaders headers) {
        headers.remove(SUBJECT_HEADER);
        headers.remove("X-Tenant");
        headers.remove(ROLE_HEADER);
    }

    private String claim(Authentication authentication, List<String> names) {
        if (!(authentication instanceof JwtAuthenticationToken token)) {
            return null;
        }
        Jwt jwt = token.getToken();
        for (String name : names) {
            Object value = jwt.getClaim(name);
            String text = asText(value);
            if (StringUtils.hasText(text)) {
                return text;
            }
        }
        return null;
    }

    /**
     * 角色优先取 claims（{@code roles}/{@code role}/{@code groups}），其次 scope。
     * 多角色用逗号连接 —— 只取第一个会让「同时是 admin 与 viewer」的账号丢权限。
     */
    private String role(Authentication authentication) {
        String fromClaims = claim(authentication, ROLE_CLAIMS);
        if (StringUtils.hasText(fromClaims)) {
            return fromClaims;
        }
        Collection<? extends GrantedAuthority> authorities = authentication.getAuthorities();
        if (authorities == null || authorities.isEmpty()) {
            return null;
        }
        return authorities.stream()
                .map(GrantedAuthority::getAuthority)
                .filter(StringUtils::hasText)
                .collect(Collectors.joining(","));
    }

    private String asText(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Collection<?> values) {
            return values.stream()
                    .map(String::valueOf)
                    .filter(StringUtils::hasText)
                    .collect(Collectors.joining(","));
        }
        return String.valueOf(value);
    }

    @Override
    public int getOrder() {
        return SecurityProperties.DEFAULT_FILTER_ORDER + 10;
    }
}
