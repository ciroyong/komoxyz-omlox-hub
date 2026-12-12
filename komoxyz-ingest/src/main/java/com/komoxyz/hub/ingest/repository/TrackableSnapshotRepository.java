package com.komoxyz.hub.ingest.repository;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.komoxyz.hub.common.model.entity.Trackable;
import com.komoxyz.hub.ingest.config.IngestProperties;
import com.komoxyz.hub.ingest.support.SnapshotMapper;

import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/**
 * trackable 快照：按 {@code location_providers} 反查。
 *
 * <p>缓存键是 <b>providerId</b> 而不是 trackable id —— 管线手里只有 provider。
 * 所以收到 {@code hub_entity_changed} 时不能只按 id 失效一个键，得扫出
 * "所有指向该 trackable 的 provider 键"。改成 trackable id 作键再反查一遍
 * 等于把多出来的一次反查搬到失效路径上，意义相同但更容易漏。
 */
@Component
public class TrackableSnapshotRepository {

    private static final String COLLECTION = "trackable";
    private static final int MAX_ENTRIES = 20_000;

    private final MongoTemplate mongo;
    private final SnapshotMapper snapshots;
    private final Cache<String, Optional<Trackable>> byProvider;

    public TrackableSnapshotRepository(MongoTemplate mongo, SnapshotMapper snapshots, IngestProperties properties) {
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

    /** 精确失效：清掉所有 {@code location_providers} 指向该 trackable 的缓存项。 */
    public void invalidate(String trackableId) {
        if (trackableId == null) {
            return;
        }
        byProvider.asMap().entrySet().removeIf(entry ->
                entry.getValue().map(trackable -> trackableId.equals(idOf(trackable))).orElse(false));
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

    private static String idOf(Trackable trackable) {
        return trackable.id() == null ? null : trackable.id().toString();
    }
}
