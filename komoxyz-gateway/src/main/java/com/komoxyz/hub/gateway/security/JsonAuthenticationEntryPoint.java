package com.komoxyz.hub.gateway.security;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.error.HubError;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

/**
 * 认证失败的统一响应：<b>401 + {@code WWW-Authenticate: Bearer} + 规范 ErrorBody</b>。
 *
 * <p>默认的 {@code BearerTokenServerAuthenticationEntryPoint} 会带 header 但 body 为空，
 * 而全站其它错误都是 {@code {"type","code","message"}}。标准客户端按 code 判定，
 * 空 body 会让它把「token 过期」显示成未知错误，所以这里自己写 body。
 *
 * <p>不把底层异常文本带出去：验签失败的细节（哪个 claim、哪把 key）属于攻击面信息。
 */
@Component
public class JsonAuthenticationEntryPoint implements ServerAuthenticationEntryPoint {

    private final ObjectMapper mapper;

    public JsonAuthenticationEntryPoint(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Mono<Void> commence(ServerWebExchange exchange, AuthenticationException ex) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        // RFC 6750：401 必须给出 challenge，否则标准客户端不会重试/刷新 token
        response.getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] body = serialize(HubError.of(HttpStatus.UNAUTHORIZED.value(),
                "authentication required: missing or invalid bearer token"));
        return response.writeWith(Mono.just(response.bufferFactory().wrap(body)));
    }

    private byte[] serialize(HubError error) {
        try {
            return mapper.writeValueAsBytes(error);
        } catch (JsonProcessingException e) {
            // 写错误体失败也不能让响应变成 500：退回最小可解析 JSON
            return ("{\"type\":\"Unauthorized\",\"code\":401,"
                    + "\"message\":\"authentication required\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        }
    }
}
