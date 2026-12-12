package com.komoxyz.hub.entity.service;

import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.patch.JsonPatch;
import com.komoxyz.hub.entity.domain.CanonicalDocumentMapper;
import com.komoxyz.hub.entity.domain.EntityType;
import com.komoxyz.hub.entity.repository.EntityRepository;
import com.komoxyz.hub.entity.service.support.Caller;
import com.komoxyz.hub.entity.service.support.EntityChangePublisher;
import com.komoxyz.hub.entity.service.support.OwnershipGuard;
import com.komoxyz.hub.entity.service.support.PatchApplier;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;

import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 五类实体共用的 CRUD / PATCH / 广播流程。
 *
 * <p>顺序是契约的一部分：
 * <ol>
 *   <li>ownership（先鉴权，避免无权限者探测资源是否存在）</li>
 *   <li>读文档 → 不存在 404</li>
 *   <li>PATCH 在内存中应用（不碰库）</li>
 *   <li>重跑 Bean Validation + 语义校验（必填字段被 remove 掉必须 422，而不是落库）</li>
 *   <li>CAS 写回（version 不匹配 409）</li>
 *   <li>写成功后才发 {@code hub.entity.changed}</li>
 * </ol>
 */
public class EntityService<T> {

    private static final Logger log = LoggerFactory.getLogger(EntityService.class);

    private final EntityType<T> type;
    private final EntityRepository<T> repository;
    private final CanonicalDocumentMapper mapper;
    private final Validator validator;
    private final EntityChangePublisher publisher;
    private final OwnershipGuard ownership;

    public EntityService(EntityType<T> type,
                         EntityRepository<T> repository,
                         CanonicalDocumentMapper mapper,
                         Validator validator,
                         EntityChangePublisher publisher,
                         OwnershipGuard ownership) {
        this.type = type;
        this.repository = repository;
        this.mapper = mapper;
        this.validator = validator;
        this.publisher = publisher;
        this.ownership = ownership;
    }

    public EntityType<T> type() {
        return type;
    }

    public List<T> findAll() {
        return repository.findAll();
    }

    public T get(String id) {
        return repository.findById(id).orElseThrow(() -> notFound(id));
    }

    /** 按任意已存字段查询（如 zone 的 {@code foreign_id}）。字段名是存储名（snake_case）。 */
    public Optional<T> findOneByField(String field, Object value) {
        return repository.findOneByField(field, value);
    }

    public T create(T model, Caller caller) {
        validate(model);
        String owner = caller == null ? null : caller.subject();
        T saved = repository.insert(model, owner);
        publisher.publish(type.entityType(), type.idOf(saved), 0L, "create");
        return saved;
    }

    public T replace(String id, T model, Caller caller) {
        Document existing = requireRaw(id);
        ownership.requireOwner(caller, existing.getString("owner"), type.entityType(), id);

        T toSave = mapper.withId(model, id, type.modelClass());
        validate(toSave);

        long version = EntityRepository.versionOf(existing);
        if (!repository.replaceWithVersion(toSave, version)) {
            throw conflict(id);
        }
        publisher.publish(type.entityType(), id, version + 1, "update");
        return toSave;
    }

    public T patch(String id, List<JsonPatch> patches, Caller caller) {
        Document existing = requireRaw(id);
        ownership.requireOwner(caller, existing.getString("owner"), type.entityType(), id);

        Document patched = PatchApplier.apply(existing, patches);
        T model = mapper.toModel(patched, type.modelClass());
        validate(model);

        long version = EntityRepository.versionOf(existing);
        if (!repository.casReplace(patched, version)) {
            throw conflict(id);
        }
        publisher.publish(type.entityType(), id, version + 1, "update");
        return model;
    }

    public void delete(String id, Caller caller) {
        Document existing = requireRaw(id);
        ownership.requireOwner(caller, existing.getString("owner"), type.entityType(), id);
        if (!repository.deleteById(id)) {
            throw notFound(id);
        }
        publisher.publish(type.entityType(), id, null, "delete");
    }

    /**
     * @return 实际删除条数，用于审计
     */
    public long deleteAll(Caller caller) {
        ownership.requireAdmin(caller, type.entityType());
        long count = repository.deleteAll();
        // 危险操作必须留下可追溯的一行：谁、删了什么、删了多少
        log.warn("bulk delete all {}, subject={}, count={}",
                type.entityType(), caller == null ? null : caller.subject(), count);
        publisher.publish(type.entityType(), "*", null, "delete");
        return count;
    }

    public long count() {
        return repository.count();
    }

    private Document requireRaw(String id) {
        return repository.findRawById(id).orElseThrow(() -> notFound(id));
    }

    /** Bean Validation（400）+ 单实体语义（422）。 */
    private void validate(T model) {
        Set<ConstraintViolation<T>> violations = validator.validate(model);
        if (!violations.isEmpty()) {
            ConstraintViolation<T> first = violations.iterator().next();
            throw HubException.badRequest(first.getPropertyPath() + ": " + first.getMessage());
        }
        type.checkSemantics(model);
    }

    private HubException notFound(String id) {
        return HubException.notFound(type.entityType() + " " + id + " does not exist");
    }

    private HubException conflict(String id) {
        return HubException.conflict(type.entityType() + " " + id + " was modified concurrently, re-read and retry");
    }
}
