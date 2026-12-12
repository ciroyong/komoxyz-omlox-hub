package com.komoxyz.hub.ops.repository;

import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

/**
 * Mongo 侧的实体计数。
 *
 * <p>只做 {@code count}，不读文档：用量报表的存量字段（{@code zones_no} 等）理论上
 * 由 {@code usage_daily} 携带，但历史行可能还没被写过，这时用它兜底，避免客户端看到
 * "明明建了 10 个 zone，报表里是 0"。
 *
 * <p>集合名是<b>单数</b>（{@code zone} / {@code fence} / {@code trackable}），与
 * entity 模块 {@code EntityTypes} 的约定一致。
 */
@Component
public class EntityCountRepository {

    private static final String ZONE = "zone";
    private static final String FENCE = "fence";
    private static final String TRACKABLE = "trackable";

    private final MongoTemplate mongo;

    public EntityCountRepository(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    public long zones() {
        return mongo.count(new Query(), ZONE);
    }

    public long fences() {
        return mongo.count(new Query(), FENCE);
    }

    public long trackables() {
        return mongo.count(new Query(), TRACKABLE);
    }
}
