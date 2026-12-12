package com.komoxyz.hub.ops.service;

import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.ops.Lease;
import com.komoxyz.hub.ops.config.HubInstance;
import com.komoxyz.hub.ops.config.OpsProperties;
import com.komoxyz.hub.ops.repository.LicenseRepository;
import com.komoxyz.hub.ops.support.LeaseLock;

import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 许可语义的两条硬约束：
 * <ul>
 *   <li>starttrial 幂等——重复点击不能刷新试用窗口</li>
 *   <li>续签抢不到 Redis 锁是 409，不是 500（这是并发，不是故障）</li>
 * </ul>
 */
class LicenseServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    private LicenseRepository repository;
    private LeaseLock lock;
    private LicenseService service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        repository = mock(LicenseRepository.class);
        lock = mock(LeaseLock.class);
        service = new LicenseService(repository, lock, new HubInstance(clock), properties(), clock);
    }

    @Test
    void startTrialIsIdempotent() {
        Document stored = new Document("tenant_id", "default")
                .append("customer_email", "trial@komoxyz.local")
                .append("trial_start", Date.from(NOW))
                .append("trial_end", Date.from(NOW.plus(Duration.ofDays(30))));
        // 第一次调用：找不到记录 → 写入 → 再读；第二次调用：直接读到已有窗口
        when(repository.find("default"))
                .thenReturn(Optional.empty(), Optional.of(stored), Optional.of(stored));

        Lease first = service.startTrial();
        Lease second = service.startTrial();

        assertThat(first.trialEndTimestamp()).isEqualTo(NOW.plus(Duration.ofDays(30)).atOffset(ZoneOffset.UTC));
        assertThat(second.trialEndTimestamp()).isEqualTo(first.trialEndTimestamp());
        assertThat(second.isTrial()).isTrue();
        // 关键断言：试用窗口只写一次，第二次不能重置
        verify(repository, times(1)).upsertTrial(eq("default"), anyString(), any(Date.class), any(Date.class));
    }

    @Test
    void renewReturns409WhenAnotherInstanceHoldsTheLease() {
        when(lock.acquire(anyString(), any(Duration.class))).thenReturn(false);

        assertThatThrownBy(service::renew)
                .isInstanceOf(HubException.class)
                .extracting(e -> ((HubException) e).status())
                .isEqualTo(409);
        verify(repository, never()).upsertLease(anyString(), any(), any(), any(), any());
    }

    @Test
    void renewWritesLeaseAndReleasesLock() {
        when(lock.acquire(anyString(), any(Duration.class))).thenReturn(true);
        when(repository.find("default")).thenReturn(Optional.empty());

        Lease lease = service.renew();

        assertThat(lease.leaseEndTimestamp()).isAfter(NOW.atOffset(ZoneOffset.UTC));
        assertThat(lease.gracePeriodTimestamp()).isAfter(lease.leaseEndTimestamp());
        verify(repository).upsertLease(eq("default"), any(), any(Date.class), any(Date.class), any(Date.class));
        verify(lock).release(anyString());
    }

    @Test
    void updateKeyRequiresAKey() {
        assertThatThrownBy(() -> service.updateKey(null))
                .isInstanceOf(HubException.class)
                .extracting(e -> ((HubException) e).status())
                .isEqualTo(400);
    }

    private static OpsProperties properties() {
        return new OpsProperties("default", "1.0.0", "1.2.1", "komoxyz",
                Duration.ofSeconds(30), Duration.ofHours(24), Duration.ofDays(7), Duration.ofDays(30),
                "trial@komoxyz.local", "lock:license:lease", "komoxyz-stream",
                "hub_location_normalized", 500, Duration.ofSeconds(2));
    }
}
