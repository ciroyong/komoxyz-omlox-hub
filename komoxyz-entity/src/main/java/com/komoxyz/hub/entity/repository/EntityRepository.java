package com.komoxyz.hub.entity.repository;

import com.komoxyz.hub.entity.domain.CanonicalDocumentMapper;
import com.komoxyz.hub.entity.domain.EntityType;

import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * 通用 Mongo 仓储：只做读写，不含业务语义。
 *
 * <p><b>乐观锁是本类的核心契约</b>：{@link #replaceWithVersion} 与 {@link #casReplace}
 * 的条件里必须带 {@code version}。省掉它就成了无条件覆盖，两个并发 PATCH 会互相吞掉修改，
 * 而且完全静默 —— 这是实体服务最难排查的一类事故。
 *
 * <p>单次查询上限 5000：规范没有分页参数，不设上限时一个大租户能把服务内存打爆。
 * 截断属于本实现的私有约束，不体现在 API 上（设计 §2.7）。
 */
public class EntityRepository<T> {

    private static final int MAX_RESULT = 5000;

    /**
     * PUT 做差集时不应 unset 的键：服务端托管字段，客户端从不提交。
     *
     * <p>{@code createdAt} / {@code owner} 必须在内：它们不在模型 JSON 里，
     * 一旦被当成「旧文档有、新文档没」的 stale 字段 unset 掉，会分别导致
     * Mongo 校验器报 {@code required [createdAt]}（code=121）与所有权被静默清空。
     */
    private static final List<String> META_KEYS = List.of("_id", "version", "createdAt", "updatedAt", "owner");

    private final EntityType<T> type;
    private final MongoTemplate mongo;
    private final CanonicalDocumentMapper mapper;

    public EntityRepository(EntityType<T> type, MongoTemplate mongo, CanonicalDocumentMapper mapper) {
        this.type = type;
        this.mongo = mongo;
        this.mapper = mapper;
    }

    public EntityType<T> type() {
        return type;
    }

    public Optional<Document> findRawById(String id) {
        return Optional.ofNullable(mongo.findById(id, Document.class, type.collection()));
    }

    public Optional<T> findById(String id) {
        return findRawById(id).map(document -> mapper.toModel(document, type.modelClass()));
    }

    public List<T> findAll() {
        return mongo.find(new Query().limit(MAX_RESULT), Document.class, type.collection()).stream()
                .map(document -> mapper.toModel(document, type.modelClass()))
                .toList();
    }

    public Optional<T> findOneByField(String field, Object value) {
        Query query = new Query(Criteria.where(field).is(value)).limit(1);
        return mongo.find(query, Document.class, type.collection()).stream()
                .findFirst()
                .map(document -> mapper.toModel(document, type.modelClass()));
    }

    /** POST：主键缺失时生成 UUID（provider/anchor 的 id 由 @NotNull 保证非空）。 */
    public T insert(T model, String owner) {
        String id = type.idOf(model);
        T toSave = model;
        if (id == null || id.isBlank()) {
            id = UUID.randomUUID().toString();
            toSave = mapper.withId(model, id, type.modelClass());
        }
        Document document = mapper.toDocument(toSave);
        Instant now = Instant.now();
        document.put("_id", id);
        // 元字段必须是 BSON 原生类型：version=int32、时间是 date，与 mongo-init.js 的
        // $jsonSchema 一致。写成 0L / ISO 字符串会被 Mongo 以 code=121 拒绝写入。
        document.put("version", 0);
        document.put("owner", owner);
        document.put("createdAt", Date.from(now));
        document.put("updatedAt", Date.from(now));
        mongo.insert(document, type.collection());
        return toSave;
    }

    /** PUT：全量替换，{@code _id} 保持路径值。 */
    public boolean replaceWithVersion(T model, long expectedVersion) {
        String id = type.idOf(model);
        Document document = mapper.toDocument(model);
        document.remove("_id");
        document.remove("version");
        document.put("updatedAt", Date.from(Instant.now()));
        // PUT 是全量替换：旧文档有、新模型没有的字段必须 unset，
        // 否则「PUT 去掉 properties」会静默不生效，而调用方拿到 200 以为改成功。
        Set<String> stale = findRawById(id)
                .map(old -> {
                    Set<String> keys = new LinkedHashSet<>(old.keySet());
                    keys.removeAll(document.keySet());
                    keys.removeAll(META_KEYS);
                    return keys;
                })
                .orElseGet(Set::of);
        return casReplaceDocument(id, document, stale, expectedVersion);
    }

    /** PATCH：调用方已在内存里改好文档并完成校验，这里只做 CAS 写回。 */
    public boolean casReplace(Document patched, long expectedVersion) {
        String id = patched.getString("_id");
        if (id == null) {
            id = patched.getString("id");
        }
        Document fields = Document.parse(patched.toJson());
        fields.remove("_id");
        fields.remove("version");
        fields.put("updatedAt", Date.from(Instant.now()));
        return casReplaceDocument(id, fields, Set.of(), expectedVersion);
    }

    private boolean casReplaceDocument(String id, Document fields, Set<String> stale, long expectedVersion) {
        Update update = new Update();
        for (Map.Entry<String, Object> entry : fields.entrySet()) {
            update.set(entry.getKey(), entry.getValue());
        }
        stale.forEach(update::unset);
        update.inc("version", 1);
        Query query = new Query(Criteria.where("_id").is(id).and("version").is(expectedVersion));
        return mongo.updateFirst(query, update, type.collection()).getModifiedCount() == 1;
    }

    public boolean deleteById(String id) {
        Query query = new Query(Criteria.where("_id").is(id));
        return mongo.remove(query, type.collection()).getDeletedCount() == 1;
    }

    public long deleteAll() {
        return mongo.remove(new Query(), type.collection()).getDeletedCount();
    }

    public long count() {
        return mongo.count(new Query(), type.collection());
    }

    public static long versionOf(Document document) {
        Object version = document.get("version");
        return version instanceof Number number ? number.longValue() : 0L;
    }
}
