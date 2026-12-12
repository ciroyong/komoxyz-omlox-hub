package com.komoxyz.hub.geofence.repository;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.komoxyz.hub.common.model.entity.LocationProvider;
import com.komoxyz.hub.geofence.config.GeofenceProperties;
import com.komoxyz.hub.geofence.support.SnapshotMapper;

import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/**
 * provider 快照：围栏判定只用到它的六个容差参数。
 *
 * <p>上报的 provider 可能<b>从未在 entity 建档</b>。这里返回 empty 而不是抛异常：
 * 围栏判定按"provider 没配参数"继续走优先级链（trackable → fence → 缺省），
 * 一条位置不该因为设备没建档就被丢掉。
 */
@Component
public class ProviderSnapshotRepository {

    private static final String COLLECTION = "provider";
    private static final int MAX_ENTRIES = 20_000;

    private final MongoTemplate mongo;
    private final SnapshotMapper snapshots;
    private final Cache<String, Optional<LocationProvider>> cache;

    public ProviderSnapshotRepository(MongoTemplate mongo, SnapshotMapper snapshots,
                                      GeofenceProperties properties) {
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
