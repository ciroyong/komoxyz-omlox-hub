package com.komoxyz.hub.ingest.repository;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.komoxyz.hub.common.model.entity.Zone;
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
 * zone 快照（Mongo 只读 + 本地 Caffeine 缓存）。
 *
 * <p>两条索引都要建缓存：{@code Location.source} 既可能是 zone 的 {@code id}（UUID），
 * 也可能是 {@code foreign_id}（现场设备自带的短标识）。每次上报都查两次 Mongo，
 * 在 5 万点/秒下这是最先倒下的地方。
 *
 * <p><b>命中不到也缓存</b>（负缓存）：未标定的 source 通常是持续的脏上报，
 * 不缓存就等于把 Mongo 变成限流器。代价是新建 zone 最多 60s 内不可见，
 * 由 {@code hub_entity_changed} 精确失效兜底。
 */
@Component
public class ZoneSnapshotRepository {

    private static final String COLLECTION = "zone";
    private static final int MAX_ENTRIES = 20_000;

    private final MongoTemplate mongo;
    private final SnapshotMapper snapshots;
    private final Cache<String, Optional<Zone>> byId;
    private final Cache<String, Optional<Zone>> byForeignId;

    public ZoneSnapshotRepository(MongoTemplate mongo, SnapshotMapper snapshots, IngestProperties properties) {
        this.mongo = mongo;
        this.snapshots = snapshots;
        Duration ttl = Duration.ofSeconds(properties.snapshotTtlSeconds());
        this.byId = Caffeine.newBuilder().maximumSize(MAX_ENTRIES).expireAfterWrite(ttl).build();
        this.byForeignId = Caffeine.newBuilder().maximumSize(MAX_ENTRIES).expireAfterWrite(ttl).build();
    }

    public Optional<Zone> findById(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        return byId.get(id, key -> load("_id", key));
    }

    public Optional<Zone> findByForeignId(String foreignId) {
        if (foreignId == null || foreignId.isBlank()) {
            return Optional.empty();
        }
        return byForeignId.get(foreignId, key -> load("foreign_id", key));
    }

    /**
     * 精确失效。
     *
     * <p>必须同时清 foreign_id 那条：只按 id 清会让"改了 foreign_id"的 zone
     * 继续从旧键命中，表现为改了配置却一直按旧标定算。
     */
    public void invalidate(String id) {
        if (id == null) {
            return;
        }
        byId.invalidate(id);
        byForeignId.asMap().entrySet()
                .removeIf(entry -> entry.getValue().map(zone -> id.equals(idOf(zone))).orElse(false));
    }

    public void clear() {
        byId.invalidateAll();
        byForeignId.invalidateAll();
    }

    private Optional<Zone> load(String field, String value) {
        Query query = new Query(Criteria.where(field).is(value)).limit(1);
        return mongo.find(query, Document.class, COLLECTION).stream()
                .findFirst()
                .map(document -> snapshots.toModel(document, Zone.class));
    }

    private static String idOf(Zone zone) {
        return zone.id() == null ? null : zone.id().toString();
    }
}
