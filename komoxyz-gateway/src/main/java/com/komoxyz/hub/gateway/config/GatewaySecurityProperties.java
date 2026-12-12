package com.komoxyz.hub.gateway.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * 网关安全配置。
 *
 * <p>只做认证（验签），不做授权：owner/role 的判定在业务模块，网关拿到 role 只是透传。
 *
 * <p>{@code publicKeyLocation} 是给测试与水内网离线部署用的固定公钥；
 * 两者只能设一个 —— 生产接 OpenID Provider 时用 {@code jwkSetUri}，密钥轮换由 JWKS 承担。
 *
 * @param jwkSetUri          OpenID Provider 的 JWKS 地址（{@code spring.security.oauth2.resourceserver.jwt.jwk-set-uri} 的等价物）
 * @param publicKeyLocation  PEM 公钥位置（{@code classpath:} / {@code file:}），为空则走 JWKS
 * @param permitAll          免认证路径，默认只有三个健康/版本端点
 */
@ConfigurationProperties(prefix = "komoxyz.gateway.security")
public record GatewaySecurityProperties(
        String jwkSetUri,
        String publicKeyLocation,
        List<String> permitAll) {

    /** 规范要求的最小白名单：健康检查与版本号是探活/握手用的，不能要求带 token。 */
    public static final List<String> DEFAULT_PERMIT_ALL = List.of(
            "/api/v1/health",
            "/api/v1/version",
            "/actuator/health",
            "/actuator/health/**");

    public GatewaySecurityProperties {
        permitAll = permitAll == null || permitAll.isEmpty() ? DEFAULT_PERMIT_ALL : List.copyOf(permitAll);
    }
}
