package com.komoxyz.hub.ops.repository;

import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

/**
 * {@code license} 集合的读写。
 *
 * <p>一个租户一行（{@code mongo-init.js} 上 {@code tenant_id} 唯一索引）。许可键、试用窗口、
 * 租约字段都放在同一文档里：它们描述的是"这个租户的授权状态"，拆成多集合只会让读一次
 * {@code /license/info} 变成三次往返。
 *
 * <p>本类不做任何业务判断（试用是否过期、租约是否该续），只负责读写，语义在
 * {@code LicenseService}。这是分层纪律：repository 只做存储访问。
 */
@Component
public class LicenseRepository {

    private static final String COLLECTION = "license";

    private final MongoTemplate mongo;

    public LicenseRepository(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    public Optional<Document> find(String tenantId) {
        return Optional.ofNullable(
                mongo.findOne(new Query(Criteria.where("tenant_id").is(tenantId)), Document.class, COLLECTION));
    }

    public void upsertLicenseKey(String tenantId, UUID licenseKey) {
        Update update = new Update()
                .set("tenant_id", tenantId)
                .set("license_key", licenseKey.toString())
                .set("updated_at", Date.from(Instant.now()));
        mongo.upsert(query(tenantId), update, COLLECTION);
    }

    public void upsertTrial(String tenantId, String customerEmail, Date trialStart, Date trialEnd) {
        Update update = new Update()
                .set("tenant_id", tenantId)
                .set("customer_email", customerEmail)
                .set("trial_start", trialStart)
                .set("trial_end", trialEnd)
                .set("updated_at", Date.from(Instant.now()));
        mongo.upsert(query(tenantId), update, COLLECTION);
    }

    public void upsertLease(String tenantId, UUID hubInstanceId, Date leaseEnd, Date graceEnd, Date updatedAt) {
        Update update = new Update()
                .set("tenant_id", tenantId)
                .set("lease_hub_instance", hubInstanceId.toString())
                .set("lease_end", leaseEnd)
                .set("grace_end", graceEnd)
                .set("updated_at", updatedAt);
        mongo.upsert(query(tenantId), update, COLLECTION);
    }

    public void clearLease(String tenantId) {
        Update update = new Update()
                .unset("lease_hub_instance")
                .unset("lease_end")
                .unset("grace_end")
                .set("updated_at", Date.from(Instant.now()));
        mongo.updateFirst(query(tenantId), update, COLLECTION);
    }

    private static Query query(String tenantId) {
        return new Query(Criteria.where("tenant_id").is(tenantId));
    }
}
