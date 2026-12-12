package com.komoxyz.hub.ops;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 运维面入口。
 *
 * <p>提供 health / version / validator / adapters 四组端点。
 * 实体计数只读 MongoDB；不持有任何可写状态，重启不影响数据面。
 */
@SpringBootApplication
public class OpsApplication {

    public static void main(String[] args) {
        SpringApplication.run(OpsApplication.class, args);
    }
}
