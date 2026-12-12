package com.komoxyz.hub.ops.service;

import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.ops.Lease;
import com.komoxyz.hub.common.model.ops.LicenseInfo;
import com.komoxyz.hub.ops.config.HubInstance;
import com.komoxyz.hub.ops.config.OpsProperties;
import com.komoxyz.hub.ops.repository.LicenseRepository;
import com.komoxyz.hub.ops.support.LeaseLock;

import org.bson.Document;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.UUID;

/**
 * 许可与租约。
 *
 * <p>{@code GET /license/lease} 在规范里是<b>续期</b>（虽然 REST 语义上像读），必须照做：
 * 客户端周期性地 GET 一次来换取新的 {@code lease_end_timestamp}。续签期间用 Redis
 * {@code lock:license:lease} 保证同一时刻只有一个实例在写——拿不到锁返回 <b>409</b>，
 * 不是 500：这是"别的实例正在续签"的正常并发，不是服务器故障。
 *
 * <p>{@code starttrial} 幂等：试用窗口一旦写进 Mongo 就不再重置，重复调用返回当前状态。
 * 否则客户端反复点击就能无限续试用。
 */
@Service
public class LicenseService {

    private final LicenseRepository repository;
    private final LeaseLock leaseLock;
    private final HubInstance instance;
    private final OpsProperties properties;
    private final Clock clock;

    public LicenseService(LicenseRepository repository, LeaseLock leaseLock,
                          HubInstance instance, OpsProperties properties, Clock clock) {
        this.repository = repository;
        this.leaseLock = leaseLock;
        this.instance = instance;
        this.properties = properties;
        this.clock = clock;
    }

    public LicenseInfo info() {
        Document document = repository.find(properties.tenantId()).orElse(null);
        String licenseKey = document == null ? null : document.getString("license_key");
        OffsetDateTime trialEnd = trialEnd(document);
        OffsetDateTime now = OffsetDateTime.now(clock);

        String info;
        String trialInfo = null;
        if (licenseKey != null && !licenseKey.isBlank()) {
            info = "license key " + licenseKey + " accepted";
        } else if (trialEnd != null) {
            boolean active = now.isBefore(trialEnd);
            info = active ? "trial active until " + trialEnd : "trial expired at " + trialEnd;
            trialInfo = active ? "trial ends at " + trialEnd : "trial ended at " + trialEnd;
        } else {
            info = "no license or trial configured";
        }
        return new LicenseInfo(info, null, trialInfo, null, null);
    }

    /**
     * 开启试用。已存在 {@code trial_end} 时原样返回，不重置。
     */
    public Lease startTrial() {
        Document document = repository.find(properties.tenantId()).orElse(null);
        OffsetDateTime trialEnd = trialEnd(document);
        if (trialEnd == null) {
            Instant now = clock.instant();
            Instant end = now.plus(properties.trialPeriod());
            String email = customerEmail(document);
            repository.upsertTrial(properties.tenantId(), email, Date.from(now), Date.from(end));
            trialEnd = end.atOffset(ZoneOffset.UTC);
            document = repository.find(properties.tenantId()).orElse(document);
        }
        OffsetDateTime grace = trialEnd.plus(properties.gracePeriod());
        return lease(document, trialEnd, trialEnd, grace, true, "trial active until " + trialEnd);
    }

    public void updateKey(UUID licenseKey) {
        if (licenseKey == null) {
            throw HubException.badRequest("license_key is required");
        }
        repository.upsertLicenseKey(properties.tenantId(), licenseKey);
    }

    /**
     * 续签租约。先抢分布式锁，抢不到直接 409。
     */
    public Lease renew() {
        String owner = instance.id().toString();
        if (!leaseLock.acquire(owner, properties.leaseLockTtl())) {
            throw HubException.conflict("another instance holds the license lease");
        }
        try {
            Instant now = clock.instant();
            Instant leaseEnd = now.plus(properties.leaseTtl());
            Instant graceEnd = leaseEnd.plus(properties.gracePeriod());
            repository.upsertLease(properties.tenantId(), instance.id(),
                    Date.from(leaseEnd), Date.from(graceEnd), Date.from(now));

            Document document = repository.find(properties.tenantId()).orElse(null);
            OffsetDateTime trialEnd = trialEnd(document);
            boolean trial = trialEnd != null && now.isBefore(trialEnd.toInstant());
            return lease(document, leaseEnd.atOffset(ZoneOffset.UTC), trialEnd,
                    graceEnd.atOffset(ZoneOffset.UTC), trial, null);
        } finally {
            leaseLock.release(owner);
        }
    }

    public void release() {
        repository.clearLease(properties.tenantId());
        leaseLock.release(instance.id().toString());
    }

    private Lease lease(Document document, OffsetDateTime leaseEnd, OffsetDateTime trialEnd,
                        OffsetDateTime graceEnd, boolean trial, String warning) {
        return new Lease(
                instance.id(),
                customerEmail(document),
                leaseEnd,
                graceEnd,
                null,
                trial,
                trialEnd,
                warning,
                null,
                null,
                null,
                null,
                null,
                null);
    }

    private String customerEmail(Document document) {
        String stored = document == null ? null : document.getString("customer_email");
        return stored == null || stored.isBlank() ? properties.customerEmail() : stored;
    }

    private static OffsetDateTime trialEnd(Document document) {
        if (document == null) {
            return null;
        }
        Date date = asDate(document.get("trial_end"));
        return date == null ? null : date.toInstant().atOffset(ZoneOffset.UTC);
    }

    private static Date asDate(Object value) {
        return value instanceof Date date ? date : null;
    }
}
