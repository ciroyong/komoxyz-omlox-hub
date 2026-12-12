package com.komoxyz.hub.ops.service;

import com.komoxyz.hub.common.model.ops.Consumption;
import com.komoxyz.hub.common.model.ops.UsageStatistics;
import com.komoxyz.hub.ops.config.HubInstance;
import com.komoxyz.hub.ops.config.OpsProperties;
import com.komoxyz.hub.ops.repository.EntityCountRepository;
import com.komoxyz.hub.ops.repository.UsageDailyRepository;
import com.komoxyz.hub.ops.repository.UsageDailyRow;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * 用量报表的口径：只读 usage_daily，字段映射是明确取舍（合并计数填主字段、其余为 0）。
 */
class ConsumptionServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-15T08:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 1, 15);

    private UsageDailyRepository usage;
    private EntityCountRepository entityCounts;
    private ConsumptionService service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        usage = mock(UsageDailyRepository.class);
        entityCounts = mock(EntityCountRepository.class);
        service = new ConsumptionService(usage, entityCounts, new HubInstance(clock), properties(), clock);
    }

    /** 合并计数：fenceevents 进/出、collisions 三阶段无法拆分，主字段取合并值，其余为 0。 */
    @Test
    void currentMapsMergedCountersIntoPrimaryFields() {
        UsageDailyRow row = new UsageDailyRow(TODAY, "default",
                10, 4, 2, 1, 3, 2, 5, 7, new BigDecimal("100.00"));
        when(usage.selectByDay(TODAY)).thenReturn(List.of(row));

        Consumption consumption = service.current();
        UsageStatistics statistics = consumption.statistics();

        assertThat(consumption.year()).isEqualTo(2026);
        assertThat(consumption.month()).isEqualTo(1);
        assertThat(statistics.locationupdatesProcessed()).isEqualTo(10);
        assertThat(statistics.fenceeventsEntryProcessed()).isEqualTo(4);
        assertThat(statistics.fenceeventsEntrySent()).isEqualTo(4);
        assertThat(statistics.fenceeventsExitProcessed()).isZero();
        assertThat(statistics.collisionsStartProcessed()).isEqualTo(2);
        assertThat(statistics.collisionsCollidingProcessed()).isZero();
        assertThat(statistics.collisionsEndProcessed()).isZero();
        assertThat(consumption.config())
                .containsEntry("zones_no", 2)
                .containsEntry("fences_no", 5)
                .containsEntry("trackables_no", 7);
    }

    /** summary 按租户合并：流量求和。 */
    @Test
    void summarySumsCountersPerTenant() {
        when(usage.selectAll()).thenReturn(List.of(
                new UsageDailyRow(TODAY.minusDays(1), "default", 10, 0, 0, 0, 0, 1, 0, 0, BigDecimal.ZERO),
                new UsageDailyRow(TODAY, "default", 20, 0, 0, 0, 0, 1, 0, 0, BigDecimal.ZERO)));

        List<Consumption> result = service.summary();

        assertThat(result).hasSize(1);
        assertThat(result.get(0).statistics().locationupdatesProcessed()).isEqualTo(30);
        // 只调 usage_daily 聚合表，不碰任何分区表 mapper
        verify(usage).selectAll();
        verifyNoMoreInteractions(usage);
    }

    @Test
    void monthExpandsOneReportPerDay() {
        when(usage.selectByMonth(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 1))).thenReturn(List.of(
                new UsageDailyRow(TODAY.minusDays(1), "default", 1, 0, 0, 0, 0, 0, 0, 0, BigDecimal.ZERO),
                new UsageDailyRow(TODAY, "default", 2, 0, 0, 0, 0, 0, 0, 0, BigDecimal.ZERO)));

        List<Consumption> result = service.month(2026, 1);

        assertThat(result).hasSize(2);
        assertThat(result).extracting(Consumption::year).containsOnly(2026);
        assertThat(result.get(1).statistics().locationupdatesProcessed()).isEqualTo(2);
    }

    private static OpsProperties properties() {
        return new OpsProperties("default", "1.0.0", "1.2.1", "komoxyz",
                Duration.ofSeconds(30), Duration.ofHours(24), Duration.ofDays(7), Duration.ofDays(30),
                "trial@komoxyz.local", "lock:license:lease", "komoxyz-stream",
                "hub_location_normalized", 500, Duration.ofSeconds(2));
    }
}
