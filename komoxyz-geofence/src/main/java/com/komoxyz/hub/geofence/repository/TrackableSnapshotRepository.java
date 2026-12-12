package com.komoxyz.hub.geofence.repository;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.komoxyz.hub.common.model.entity.Trackable;
import com.komoxyz.hub.geofence.config.GeofenceProperties;
import com.komoxyz.hub.geofence.support.SnapshotMapper;

import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * trackable 快照：按 {@code location_providers} 反查（状态机手里只有 provider_id）。
 *
 * <p>缓存键是 <b>provider_id</b> 而不是 trackable id，所以收到
 * {@code hub_entity_changed:trackable} 时无法精确失效某一个键 ——
 * 这里选择<b>整表清空</b>：trackable 数量通常远小于 provider，重建代价是一次 Mongo 查询，
 * 比"扫全部键找出指向该 trackable 的项"更简单可靠。
 */
@Component
public class TrackableSnapshotRepository {

    private static final String COLLECTION = "trackable";
    private static final int MAX_ENTRIES = 20_000;

    private final MongoTemplate mongo;
    private final SnapshotMapper snapshots;
    private final Cache<String, Optional<Trackable>> byProvider;

    public TrackableSnapshotRepository(MongoTemplate mongo, SnapshotMapper snapshots,
                                       GeofenceProperties properties) {
        this.mongo = mongo;
        this.snapshots = snapshots;
        this.byProvider = Caffeine.newBuilder()
                .maximumSize(MAX_ENTRIES)
                .expireAfterWrite(Duration.ofSeconds(properties.snapshotTtlSeconds()))
                .build();
    }

    public Optional<Trackable> findByProvider(String providerId) {
        if (providerId == null || providerId.isBlank()) {
            return Optional.empty();
        }
        return byProvider.get(providerId, this::loadByProvider);
    }

    /**
     * 按 id 取 trackable（{@code GET /trackables/{id}/fences} 反查用）。
     *
     * <p><b>不缓存</b>：反查端点低频，且 trackable 的容差参数随时可能被 PATCH 改掉；
     * 这里再挂一张 60s 的缓存只会多一个“刚改完参数、反查还是旧行为”的坑。
     */
    public Optional<Trackable> findById(String trackableId) {
        if (trackableId == null || trackableId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(mongo.findById(trackableId, Document.class, COLLECTION))
                .map(document -> snapshots.toModel(document, Trackable.class));
    }

    /**
     * 反查绑定了给定 provider 的 trackable（{@code GET /fences/{id}/trackables} 用）。
     *
     * <p>规范里 trackable 自己不带位置，“它在不在围栏内”只能由<b>绑定的 provider</b> 的位置决定：
     * 先得到围栏内的 provider 集合，再用 {@code location_providers} 反查 trackable。
     * 走的是 {@code ix_trackable_providers} 索引。
     */
    public List<Trackable> findByProviders(Collection<String> providerIds) {
        if (providerIds == null || providerIds.isEmpty()) {
            return List.of();
        }
        Query query = new Query(Criteria.where("location_providers").in(providerIds));
        return mongo.find(query, Document.class, COLLECTION).stream()
                .map(document -> snapshots.toModel(document, Trackable.class))
                .toList();
    }

    public void clear() {
        byProvider.invalidateAll();
    }

    private Optional<Trackable> loadByProvider(String providerId) {
        Query query = new Query(Criteria.where("location_providers").is(providerId)).limit(1);
        return mongo.find(query, Document.class, COLLECTION).stream()
                .findFirst()
                .map(document -> snapshots.toModel(document, Trackable.class));
    }
}
