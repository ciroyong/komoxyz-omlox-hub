package com.komoxyz.hub.gateway.filter;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 身份透传的三条红线：
 * <ol>
 *   <li>验签后的身份覆盖客户端同名头（防伪造）；</li>
 *   <li>匿名请求（白名单）也要剥掉伪造头，不能留旁路；</li>
 *   <li>单租户部署：客户端自带的租户头一律剥掉，既不注入也不消费。</li>
 * </ol>
 */
class IdentityHeaderFilterTest {

    /** HTTP 头名不区分大小写；测试里用小写，避免把已删除的租户常量名带回来。 */
    private static final String CLIENT_TENANT = "x-tenant";

    private final IdentityHeaderFilter filter = new IdentityHeaderFilter();

    @Test
    void forgedClientHeadersAreReplacedByTokenIdentity() {
        Authentication authentication = authentication(token("alice", List.of("viewer", "planner")));
        ServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest
                .get("/api/v1/zones")
                .header("X-Subject", "admin")
                .header(CLIENT_TENANT, "evil-corp")
                .header("X-Role", "admin")
                .build());

        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();
        filter.filter(exchange, capture(downstream))
                .contextWrite(ReactiveSecurityContextHolder.withAuthentication(authentication))
                .block();

        HttpHeaders headers = downstream.get().getRequest().getHeaders();
        assertEquals("alice", headers.getFirst(IdentityHeaderFilter.SUBJECT_HEADER));
        assertEquals("viewer,planner", headers.getFirst(IdentityHeaderFilter.ROLE_HEADER));
        assertTrue(headers.getOrEmpty(CLIENT_TENANT).isEmpty());
    }

    @Test
    void anonymousRequestStillLosesForgedHeaders() {
        ServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest
                .get("/api/v1/health")
                .header("X-Subject", "admin")
                .header(CLIENT_TENANT, "evil-corp")
                .build());

        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();
        filter.filter(exchange, capture(downstream)).block();

        ServerHttpRequest forwarded = downstream.get().getRequest();
        assertFalse(forwarded.getHeaders().containsKey(IdentityHeaderFilter.SUBJECT_HEADER));
        assertTrue(forwarded.getHeaders().getOrEmpty(CLIENT_TENANT).isEmpty());
    }

    @Test
    void anonymousRequestWithoutHeadersIsForwardedWithoutIdentity() {
        ServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/health").build());

        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();
        filter.filter(exchange, capture(downstream)).block();

        HttpHeaders headers = downstream.get().getRequest().getHeaders();
        assertFalse(headers.containsKey(IdentityHeaderFilter.SUBJECT_HEADER));
        assertFalse(headers.containsKey(IdentityHeaderFilter.ROLE_HEADER));
        assertTrue(headers.getOrEmpty(CLIENT_TENANT).isEmpty());
    }

    @Test
    void roleFallsBackToAuthoritiesWhenTokenHasNoRoleClaim() {
        Authentication authentication = authentication(token("bob", null));
        ServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/zones").build());

        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();
        filter.filter(exchange, capture(downstream))
                .contextWrite(ReactiveSecurityContextHolder.withAuthentication(authentication))
                .block();

        HttpHeaders headers = downstream.get().getRequest().getHeaders();
        assertEquals("bob", headers.getFirst(IdentityHeaderFilter.SUBJECT_HEADER));
        // token 没有 roles/groups claim 时回落到 authorities，而不是丢空
        assertEquals("SCOPE_read", headers.getFirst(IdentityHeaderFilter.ROLE_HEADER));
        assertTrue(headers.getOrEmpty(CLIENT_TENANT).isEmpty());
    }

    private static org.springframework.web.server.WebFilterChain capture(
            AtomicReference<ServerWebExchange> downstream) {
        return exchange -> {
            downstream.set(exchange);
            return Mono.empty();
        };
    }

    private static Jwt token(String subject, List<String> roles) {
        Jwt.Builder builder = Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .subject(subject)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60));
        if (roles != null) {
            builder.claim("roles", roles);
        }
        return builder.build();
    }

    private static Authentication authentication(Jwt jwt) {
        // 单参构造器不会 setAuthenticated(true)，真实 resource server 用的是 3 参构造器
        return new JwtAuthenticationToken(jwt,
                List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("SCOPE_read")),
                jwt.getSubject());
    }
}
