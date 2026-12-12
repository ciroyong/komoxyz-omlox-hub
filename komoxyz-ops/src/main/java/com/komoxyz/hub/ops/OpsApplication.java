package com.komoxyz.hub.ops;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 运维面入口。
 *
 * <p>提供 stats / license / health / version / validator / adapters 六组端点。
 * 是唯一同时连 MongoDB（实体计数）与 PostgreSQL（用量汇总）的模块 ——
 * 注意不要在同一事务里跨这两库写。
 */
@SpringBootApplication
public class OpsApplication {

    public static void main(String[] args) {
        SpringApplication.run(OpsApplication.class, args);
    }
}
