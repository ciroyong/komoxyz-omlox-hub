package com.komoxyz.hub.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * API 网关入口。
 *
 * <p>职责：统一入口 {@code /api/v1/**}、omlox 兼容别名 {@code /deephub/v1|v2/**} 重写、
 * 服务发现转发、限流。业务逻辑一概不放这里。
 *
 * <p>注意：本模块是 WebFlux 栈。pom 里刻意没有 {@code spring-boot-starter-web}，
 * 一旦有人加进来，Servlet 容器会抢占 8080，Gateway 路由全部失效。
 */
@SpringBootApplication
public class GatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(GatewayApplication.class, args);
    }
}
