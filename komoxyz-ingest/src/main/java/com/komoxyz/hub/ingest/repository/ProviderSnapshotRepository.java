package com.komoxyz.hub.ingest.repository;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.komoxyz.hub.common.model.entity.LocationProvider;
import com.komoxyz.hub.ingest.config.IngestProperties;
import com.komoxyz.hub.ingest.support.SnapshotMapper;

import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/**
 * provider 快照：管线里只用它取 {@code fence_timeout} 与 {@code type}。
 *
 * <p>上报的 provider 可能<b>从未在 entity 里注册</b>（现场先接线后建档是常态）。
 * 这里返回 {@code Optional.empty()} 而不是抛 404：位置上报不该因为设备没建档就被拒，
 * 取不到的字段一律按缺省值走。
 */
@Component
public class ProviderSnapshotRepository {

    private static final String COLLECTION = "provider";
    private static final int MAX_ENTRIES = 20_000;

    private final MongoTemplate mongo;
    private final SnapshotMapper snapshots;
    private final Cache<String, Optional<LocationProvider>> cache;

    public ProviderSnapshotRepository(MongoTemplate mongo, SnapshotMapper snapshots, IngestProperties properties) {
        this.mongo = mongo;
        this.snapshots = snapshots;
        this.cache = Caffeine.newBuilder()
                .maximumSize(MAX_ENTRIES)
                .expireAfterWrite(Duration.ofSeconds(properties.snapshotTtlSeconds()))
                .build();
    }

    public Optional<LocationProvider> findById(String providerId) {
        if (providerId == null || providerId.isBlank()) {
            return Optional.empty();
        }
        return cache.get(providerId, key -> Optional.ofNullable(mongo.findById(key, Document.class, COLLECTION))
                .map(document -> snapshots.toModel(document, LocationProvider.class)));
    }

    public void invalidate(String providerId) {
        if (providerId != null) {
            cache.invalidate(providerId);
        }
    }

    public void clear() {
        cache.invalidateAll();
    }
}
