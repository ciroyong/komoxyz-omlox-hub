package com.komoxyz.hub.history.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.model.entity.Fence;
import com.komoxyz.hub.common.model.entity.Zone;

import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 围栏 / zone 的<b>只读</b> Mongo 快照。
 *
 * <p>为什么 history 要连 Mongo：{@code /fences/{id}/locations|motions} 需要围栏几何做
 * {@code ST_Contains}，{@code crs=local} 需要 zone 的标定参数。本模块仍然是
 * "唯一写 PG 轨迹的模块" —— 对 Mongo 只读，且不做任何缓存重建/广播。
 *
 * <p>不缓存：围栏/zone 的读取只发生在<b>查询请求</b>（低频），不是每条位置都读；
 * 加缓存反而要处理失效，收益极小。消费链路为 {@code fence_event.zone_id} 保留 null，
 * 不在写入路径上反查 Mongo。
 */
@Component
public class FenceSnapshotRepository {

    private static final Logger log = LoggerFactory.getLogger(FenceSnapshotRepository.class);

    private static final String FENCE_COLLECTION = "fence";
    private static final String ZONE_COLLECTION = "zone";

    /** 存储层元字段：规范模型里没有这些名字，必须先剥掉再转 Jackson。 */
    private static final List<String> META_FIELDS = List.of("_id", "version", "owner", "createdAt", "updatedAt");

    private final MongoTemplate mongo;
    private final ObjectMapper mapper;

    public FenceSnapshotRepository(MongoTemplate mongo, ObjectMapper mapper) {
        this.mongo = mongo;
        this.mapper = mapper;
    }

    public Optional<Fence> fence(UUID fenceId) {
        if (fenceId == null) {
            return Optional.empty();
        }
        return read(FENCE_COLLECTION, fenceId.toString(), Fence.class);
    }

    /** zone 主键在路径/查询参数里是字符串（Mongo 的 {@code _id} 也是字符串）。 */
    public Optional<Zone> zone(String zoneId) {
        if (zoneId == null || zoneId.isBlank()) {
            return Optional.empty();
        }
        return read(ZONE_COLLECTION, zoneId.trim(), Zone.class);
    }

    public Optional<Zone> zone(UUID zoneId) {
        return zoneId == null ? Optional.empty() : zone(zoneId.toString());
    }

    private <T> Optional<T> read(String collection, String id, Class<T> type) {
        Document document = mongo.findById(id, Document.class, collection);
        if (document == null) {
            return Optional.empty();
        }
        Document copy = Document.parse(document.toJson());
        META_FIELDS.forEach(copy::remove);
        try {
            return Optional.of(mapper.treeToValue(mapper.valueToTree(copy), type));
        } catch (JsonProcessingException | IllegalArgumentException e) {
            // 一条脏文档不该让整个查询 500：按"找不到"处理，由调用方回 404/422。
            log.warn("skipping unreadable {} document {}: {}", collection, id, e.getMessage());
            return Optional.empty();
        }
    }
}
