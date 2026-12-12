package com.komoxyz.hub.gateway.config;

import com.komoxyz.hub.gateway.security.JsonAuthenticationEntryPoint;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.interfaces.RSAPublicKey;

/**
 * 网关的安全链：JWT 验签 + 白名单，不做授权（owner 校验在业务模块）。
 *
 * <p>解码器只有两种来源：
 * <ol>
 *   <li>{@code komoxyz.gateway.security.jwk-set-uri} —— 生产接 OpenID Provider，密钥轮换交给 JWKS；</li>
 *   <li>{@code komoxyz.gateway.security.public-key-location} —— 离线部署 / 联调用的固定 PEM 公钥。</li>
 * </ol>
 * 两者都没配时<b>不注册解码器</b>（返回 {@code null} 不会产生可用 bean），安全链因此不启用
 * resource server：除白名单外一律 401。这样本地只跑路由也能启动，不会因为缺 token 配置直接
 * 拒绝启动；代价是"忘了配 token 源"时表现是全部 401 而不是启动报错 —— 生产用 Nacos 配置中心
 * 下发该项即可避免。
 *
 * <p>{@link #springSecurityFilterChain} 用 {@code getIfAvailable()} 取解码器：既兼容本类注册的，
 * 也兼容 {@code spring.security.oauth2.resourceserver.jwt.jwk-set-uri} 触发的 Boot 自动配置。
 * 若两个来源同时存在会拿到 2 个 bean 而抛歧义，因此本类的解码器带
 * {@link ConditionalOnMissingBean}：标准属性存在时让给 Boot。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({GatewaySecurityProperties.class, RateLimitProperties.class})
public class GatewaySecurityConfig {

    @Bean
    SecurityWebFilterChain springSecurityFilterChain(ServerHttpSecurity http,
            GatewaySecurityProperties properties,
            JsonAuthenticationEntryPoint entryPoint,
            ObjectProvider<ReactiveJwtDecoder> jwtDecoders) {
        ReactiveJwtDecoder decoder = jwtDecoders.getIfAvailable();
        http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                // 网关没有表单/HTTP Basic 登录入口；关闭它们可避免默认登录页与 challenge 干扰 API 客户端
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .authorizeExchange(ex -> ex
                        // CORS 预检不带 token。这里只放行 OPTIONS，实际预检由
                        // RoutePredicateHandlerMapping 用 spring.cloud.gateway.globalcors 应答，
                        // 不复制一份 CORS 配置。
                        .pathMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .pathMatchers(properties.permitAll().toArray(String[]::new)).permitAll()
                        .anyExchange().authenticated())
                .exceptionHandling(e -> e.authenticationEntryPoint(entryPoint));
        if (decoder != null) {
            http.oauth2ResourceServer(resource -> resource.jwt(jwt -> jwt.jwtDecoder(decoder)));
        }
        return http.build();
    }

    /**
     * 未配置任何 key 源时返回 {@code null}：不产生可用解码器，安全链退化为"白名单之外全 401"。
     */
    @Bean
    @ConditionalOnMissingBean(ReactiveJwtDecoder.class)
    ReactiveJwtDecoder gatewayJwtDecoder(GatewaySecurityProperties properties) {
        if (StringUtils.hasText(properties.jwkSetUri())) {
            return NimbusReactiveJwtDecoder.withJwkSetUri(properties.jwkSetUri()).build();
        }
        if (StringUtils.hasText(properties.publicKeyLocation())) {
            return publicKeyDecoder(properties.publicKeyLocation());
        }
        return null;
    }

    private ReactiveJwtDecoder publicKeyDecoder(String location) {
        Resource resource = new DefaultResourceLoader().getResource(location);
        try (InputStream in = resource.getInputStream()) {
            RSAPublicKey key = RsaKeyConverters.x509().convert(in);
            return NimbusReactiveJwtDecoder.withPublicKey(key).build();
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read JWT public key from " + location, e);
        }
    }
}
