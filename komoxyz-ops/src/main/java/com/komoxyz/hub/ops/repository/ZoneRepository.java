package com.komoxyz.hub.ops.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.model.entity.Zone;

import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * {@code zone} 集合的只读访问。
 *
 * <p>为什么不复用 entity 的 {@code CanonicalDocumentMapper}：运维面与 entity 是两个
 * 独立模块，ops 的 pom 不依赖 entity（否则会把整个 CRUD/广播依赖拖进来）。这里用同一套
 * 约简：读 {@link Document} → 去掉服务端托管字段 → 交给全站同一个 snake_case ObjectMapper
 * 还原成规范 {@link Zone}。存储形态没变，只是复用了 JSON 这一层契约。
 */
@Component
public class ZoneRepository {

    private static final String COLLECTION = "zone";

    /** 服务端托管字段，不属于规范 Zone，反序列化前必须剔除。 */
    private static final List<String> META_FIELDS =
            List.of("_id", "version", "owner", "createdAt", "updatedAt");

    private final MongoTemplate mongo;
    private final ObjectMapper mapper;

    public ZoneRepository(MongoTemplate mongo, ObjectMapper mapper) {
        this.mongo = mongo;
        this.mapper = mapper;
    }

    public List<Zone> findAll() {
        return mongo.findAll(Document.class, COLLECTION).stream()
                .map(this::toZone)
                .toList();
    }

    public Optional<Zone> findById(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        Document document = mongo.findOne(new Query(Criteria.where("_id").is(id)), Document.class, COLLECTION);
        return Optional.ofNullable(document).map(this::toZone);
    }

    private Zone toZone(Document document) {
        Document copy = Document.parse(document.toJson());
        // entity 写入时文档里既有 id 也有 _id；但历史数据/外部导入可能只有 _id。
        // 规范 Zone.id 是必填，回读时用 _id 兜底，否则运维面会输出没有 id 的 zone。
        // 仅当 _id 是 UUID 形态时才回填：ObjectId 之类的值塞进 Zone.id(UUID) 会让整个列表 500。
        if (copy.get("id") == null) {
            Object raw = copy.get("_id");
            if (raw != null && isUuid(raw.toString())) {
                copy.put("id", raw.toString());
            }
        }
        META_FIELDS.forEach(copy::remove);
        return mapper.convertValue(copy, Zone.class);
    }

    private static boolean isUuid(String value) {
        try {
            UUID.fromString(value);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
