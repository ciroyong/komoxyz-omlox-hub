package com.komoxyz.hub.entity;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 实体 CRUD 服务入口。
 *
 * <p>唯一写 MongoDB 的模块。Zone / Trackable / Provider / Fence / Anchor / LocatingRule
 * 的增删改查与 PATCH 语义都在这里，其他模块只读缓存快照。
 */
@SpringBootApplication
public class EntityApplication {

    public static void main(String[] args) {
        SpringApplication.run(EntityApplication.class, args);
    }
}
