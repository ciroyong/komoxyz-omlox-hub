package com.komoxyz.hub.gateway;

import com.komoxyz.hub.gateway.support.TestTokens;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * 安全链的端到端断言：401 语义、白名单、有效 token。
 *
 * <p>下游服务不启动（discovery 关闭）：白名单与 token 校验发生在路由转发之前，
 * 断言"不是 401/403"即可证明放行；真正的 200 由真机冒烟覆盖。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.cloud.nacos.discovery.enabled=false",
        "spring.cloud.nacos.discovery.register-enabled=false",
        "spring.cloud.discovery.enabled=false",
        "komoxyz.gateway.rate-limit.enabled=false",
        "komoxyz.gateway.security.public-key-location=classpath:jwt/test-public.pem",
        "logging.level.root=WARN"
})
class SecurityConfigTest {

    @LocalServerPort
    private int port;

    private WebTestClient client;

    @BeforeEach
    void setUp() {
        client = WebTestClient.bindToServer()
                .baseUrl("http://127.0.0.1:" + port)
                .build();
    }

    @Test
    void missingTokenIsRejectedWith401AndBearerChallenge() {
        client.get().uri("/api/v1/zones")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().valueMatches(HttpHeaders.WWW_AUTHENTICATE, "Bearer.*")
                .expectBody()
                .jsonPath("$.code").isEqualTo(401)
                .jsonPath("$.type").isEqualTo("Unauthorized");
    }

    @Test
    void garbageTokenIsRejectedWith401() {
        client.get().uri("/api/v1/zones")
                .header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void healthIsReachableWithoutToken() {
        client.get().uri("/api/v1/health")
                .exchange()
                .expectStatus().value(status -> assertNotEquals(401, status));
    }

    @Test
    void versionIsReachableWithoutToken() {
        client.get().uri("/api/v1/version")
                .exchange()
                .expectStatus().value(status -> assertNotEquals(401, status));
    }

    @Test
    void actuatorHealthIsReachableWithoutToken() {
        client.get().uri("/actuator/health")
                .exchange()
                .expectStatus().value(status -> assertNotEquals(401, status));
    }

    @Test
    void validTokenPassesTheSecurityChain() {
        client.get().uri("/api/v1/version")
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("alice"))
                .exchange()
                .expectStatus().value(status -> assertNotEquals(401, status))
                .expectStatus().value(status -> assertNotEquals(403, status));
    }

    @Test
    void tokenSignedByAnotherKeyIsRejected() {
        // 结构合法但签名不对：只截掉 signature 的最后一位，避免用别人的密钥造 token
        String bearer = TestTokens.bearer("mallory");
        String tampered = bearer.substring(0, bearer.length() - 2) + (bearer.endsWith("A") ? "BB" : "AA");
        client.get().uri("/api/v1/version")
                .header(HttpHeaders.AUTHORIZATION, tampered)
                .exchange()
                .expectStatus().isUnauthorized();
    }
}
