package com.komoxyz.hub.ingest.repository;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.komoxyz.hub.common.crs.AnchorResolver;
import com.komoxyz.hub.common.model.entity.Anchor;
import com.komoxyz.hub.ingest.config.IngestProperties;
import com.komoxyz.hub.ingest.support.SnapshotMapper;

import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * {@link AnchorResolver} 的 Mongo 实现：gcp 型 zone 只给 {@code anchor_ids} 时，
 * 控制点要从 anchor 文档里取。
 *
 * <p>缺一半坐标的 anchor 由 {@code DefaultCrsService} 跳过，这里原样返回，
 * 不做"补全"或"猜一个"—— 猜出来的标定会把整片区域的坐标算偏。
 *
 * <p>必须缓存：{@code GcpAffineSolver} 虽然有 zone 级缓存，但每个新 zone 首次求解
 * 都会把该 zone 的 anchor 全查一遍。
 */
@Component
public class MongoAnchorLookup implements AnchorResolver {

    private static final String COLLECTION = "anchor";

    private final MongoTemplate mongo;
    private final SnapshotMapper snapshots;
    private final Cache<String, Anchor> cache;

    public MongoAnchorLookup(MongoTemplate mongo, SnapshotMapper snapshots, IngestProperties properties) {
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
