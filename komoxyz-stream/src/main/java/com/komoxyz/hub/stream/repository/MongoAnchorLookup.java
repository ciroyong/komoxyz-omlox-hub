package com.komoxyz.hub.stream.repository;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.komoxyz.hub.common.crs.AnchorResolver;
import com.komoxyz.hub.common.model.entity.Anchor;
import com.komoxyz.hub.stream.config.StreamProperties;
import com.komoxyz.hub.stream.support.SnapshotMapper;

import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * {@link AnchorResolver} 的 Mongo 实现：gcp 型 zone 只给 {@code anchor_ids} 时，
 * 控制点要从 anchor 文档里取。
 *
 * <p>没有它，这类 zone 的 {@code local} 投影会直接抛"没有可用控制点" ——
 * 而"只填 anchor_ids 不填 ground_control_points"恰恰是最常见的现场配置方式
 * （标定数据本来就存在 anchor 上，没人会再抄一份到 zone）。
 *
 * <p>缺一半坐标的 anchor 由 {@code DefaultCrsService} 跳过，这里原样返回，
 * 不做"补全"或"猜一个"——猜出来的标定会把整片区域的坐标算偏。
 */
@Component
public class MongoAnchorLookup implements AnchorResolver {

    private static final String COLLECTION = "anchor";

    private final MongoTemplate mongo;
    private final SnapshotMapper snapshots;
    private final Cache<String, Anchor> cache;

    public MongoAnchorLookup(MongoTemplate mongo, SnapshotMapper snapshots, StreamProperties properties) {
        this.mongo = mongo;
        this.snapshots = snapshots;
        this.cache = Caffeine.newBuilder()
                .maximumSize(20_000)
                .expireAfterWrite(Duration.ofSeconds(properties.snapshotTtlSeconds()))
                .build();
    }

    @Override
    public Anchor find(String anchorId) {
        if (anchorId == null || anchorId.isBlank()) {
            return null;
        }
        return cache.get(anchorId, key -> {
            Document document = mongo.findById(key, Document.class, COLLECTION);
            return document == null ? null : snapshots.toModel(document, Anchor.class);
        });
    }

    public void invalidate(String anchorId) {
        if (anchorId != null) {
            cache.invalidate(anchorId);
        }
    }

    public void clear() {
        cache.invalidateAll();
    }
}
