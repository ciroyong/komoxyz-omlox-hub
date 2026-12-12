package com.komoxyz.hub.geofence.repository;

import com.komoxyz.hub.common.model.entity.Fence;
import com.komoxyz.hub.geofence.domain.FenceIndex;
import com.komoxyz.hub.geofence.support.SnapshotMapper;

import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 围栏定义（Mongo {@code fence}）与内存索引之间的桥。
 *
 * <p>围栏定义只在 entity 里改，本服务只有<b>全量重建</b>一种刷新方式：
 * 消费 {@code hub_entity_changed} 且 {@code entityType=fence} 时调 {@link #rebuild()}。
 *
 * <p>启动时 {@code @PostConstruct} 载入一次：不预热的话第一条位置会去查索引发现是空的，
 * 而"没有围栏"和"围栏还没加载"在业务上完全是两件事。
 *
 * <p>单条围栏解析失败只跳过并记 WARN：一条脏围栏不该让整个索引清零
 * （那会让所有围栏一起失效，比少一条围栏严重得多）。
 */
@Component
public class FenceRepository {

    private static final String COLLECTION = "fence";

    private static final Logger log = LoggerFactory.getLogger(FenceRepository.class);

    private final MongoTemplate mongo;
    private final SnapshotMapper snapshots;
    private final FenceIndex index;

    public FenceRepository(MongoTemplate mongo, SnapshotMapper snapshots, FenceIndex index) {
        this.mongo = mongo;
        this.snapshots = snapshots;
        this.index = index;
    }

    @PostConstruct
    public void loadOnStartup() {
        rebuild();
    }

    public void rebuild() {
        long startedAt = System.nanoTime();
        List<Fence> fences = new ArrayList<>();
        for (Document document : mongo.findAll(Document.class, COLLECTION)) {
            try {
                fences.add(snapshots.toModel(document, Fence.class));
            } catch (IllegalArgumentException e) {
                log.warn("skipping unreadable fence document {}: {}",
                        document.get("_id"), e.getMessage());
            }
        }
        index.rebuild(fences);
        long elapsedMicros = (System.nanoTime() - startedAt) / 1_000;
        log.info("fence index rebuilt from {}: {} fences in {}us", COLLECTION, index.size(), elapsedMicros);
    }

    public java.util.Optional<Fence> find(UUID fenceId) {
        return index.find(fenceId);
    }
}
