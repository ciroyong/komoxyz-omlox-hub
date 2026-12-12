package com.komoxyz.hub.ops.service;

import com.komoxyz.hub.common.model.ops.Consumption;
import com.komoxyz.hub.common.model.ops.UsageStatistics;
import com.komoxyz.hub.ops.config.HubInstance;
import com.komoxyz.hub.ops.config.OpsProperties;
import com.komoxyz.hub.ops.repository.EntityCountRepository;
import com.komoxyz.hub.ops.repository.UsageDailyRepository;
import com.komoxyz.hub.ops.repository.UsageDailyRow;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 用量报表。
 *
 * <p><b>全部口径来自 {@code usage_daily}</b>，不实时扫 {@code location_history}——
 * 后者是几十亿行的月分区表，一次报表查询就能把库拖垮（T08 §3.1 红线）。
 *
 * <p>三个端点的语义不同，聚合方式也不同：
 * <ul>
 *   <li>{@code summary}：按租户把全部历史行合并成一条（流量求和、存量取最大）</li>
 *   <li>{@code current}：只取当日行；history 每 flush（默认 1s）就更新当日行，
 *       所以它就是"实时"的，不需要再加一个独立的实时增量计数器</li>
 *   <li>{@code {year}/{month}}：该月按天展开，一天一条</li>
 * </ul>
 *
 * <p><b>字段映射的取舍</b>：{@code usage_daily} 把围栏进出、碰撞三阶段都合并成一个计数列，
 * 无法拆分。因此 {@code *_processed}/{@code *_sent}/{@code *_geojson_sent} 取同一个合并值，
 * 而 {@code exit}/{@code colliding}/{@code end} 置 0。这是本实现的明确取舍，不是漏算。
 */
@Service
public class ConsumptionService {

    private final UsageDailyRepository usage;
    private final EntityCountRepository entityCounts;
    private final HubInstance instance;
    private final OpsProperties properties;
    private final Clock clock;

    public ConsumptionService(UsageDailyRepository usage, EntityCountRepository entityCounts,
                              HubInstance instance, OpsProperties properties, Clock clock) {
        this.usage = usage;
        this.entityCounts = entityCounts;
        this.instance = instance;
        this.properties = properties;
        this.clock = clock;
    }

    public List<Consumption> summary() {
        Map<String, List<UsageDailyRow>> byTenant = new LinkedHashMap<>();
        for (UsageDailyRow row : usage.selectAll()) {
            byTenant.computeIfAbsent(row.tenantId(), key -> new ArrayList<>()).add(row);
        }
        List<Consumption> result = new ArrayList<>(byTenant.size());
        byTenant.forEach((tenant, rows) -> result.add(build(tenant, rows, null, null, "all")));
        return result;
    }

    public Consumption current() {
        LocalDate today = LocalDate.now(clock);
        List<UsageDailyRow> rows = usage.selectByDay(today).stream()
                .filter(row -> properties.tenantId().equals(row.tenantId()))
                .toList();
        return build(properties.tenantId(), rows, today.getYear(), today.getMonthValue(), "day:" + today);
    }

    public List<Consumption> month(int year, int month) {
        LocalDate first = LocalDate.of(year, month, 1);
        LocalDate next = first.plusMonths(1);
        List<UsageDailyRow> rows = usage.selectByMonth(first, next).stream()
                .filter(row -> properties.tenantId().equals(row.tenantId()))
                .sorted(Comparator.comparing(UsageDailyRow::day))
                .toList();
        List<Consumption> result = new ArrayList<>(rows.size());
        for (UsageDailyRow row : rows) {
            result.add(build(row.tenantId(), List.of(row), year, month, "day:" + row.day()));
        }
        return result;
    }

    private Consumption build(String tenantId, List<UsageDailyRow> rows,
                              Integer year, Integer month, String periodKey) {
        long locations = 0;
        long fenceEvents = 0;
        long collisionEvents = 0;
        long proximityUpdates = 0;
        long trackableMotions = 0;
        int zones = 0;
        int fences = 0;
        int trackables = 0;
        BigDecimal zoneSqm = BigDecimal.ZERO;
        LocalDate earliest = null;
        LocalDate latest = null;

        for (UsageDailyRow row : rows) {
            locations += row.locationUpdates();
            fenceEvents += row.fenceEvents();
            collisionEvents += row.collisionEvents();
            proximityUpdates += row.proximityUpdates();
            trackableMotions += row.trackableMotions();
            zones = Math.max(zones, row.zonesNo());
            fences = Math.max(fences, row.fencesNo());
            trackables = Math.max(trackables, row.trackablesNo());
            if (row.zoneSqm() != null && row.zoneSqm().compareTo(zoneSqm) > 0) {
                zoneSqm = row.zoneSqm();
            }
            if (row.day() != null) {
                earliest = earliest == null || row.day().isBefore(earliest) ? row.day() : earliest;
                latest = latest == null || row.day().isAfter(latest) ? row.day() : latest;
            }
        }

        // 历史行可能还没写存量字段：用 Mongo 当前计数兜底，避免"明明建了 zone 报表还是 0"
        if (zones == 0 && fences == 0 && trackables == 0) {
            zones = (int) entityCounts.zones();
            fences = (int) entityCounts.fences();
            trackables = (int) entityCounts.trackables();
        }

        LocalDate today = LocalDate.now(clock);
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("zones_no", zones);
        config.put("fences_no", fences);
        config.put("trackables_no", trackables);
        config.put("zone_sqm", zoneSqm);

        Map<String, Object> range = new LinkedHashMap<>();
        range.put("start", (earliest == null ? today : earliest).toString());
        range.put("end", (latest == null ? today : latest).toString());

        UsageStatistics statistics = new UsageStatistics(
                deterministicId("stats:" + tenantId + ":" + periodKey),
                instance.id(),
                null,
                null,
                instance.uptimeSeconds(clock),
                range,
                locations, locations, locations,
                fenceEvents, fenceEvents, fenceEvents,
                0L, 0L, 0L,
                proximityUpdates,
                trackableMotions, trackableMotions, trackableMotions,
                collisionEvents, collisionEvents,
                0L, 0L,
                0L, 0L);

        return new Consumption(
                deterministicId("consumption:" + tenantId + ":" + periodKey),
                OffsetDateTime.now(clock),
                year,
                month,
                config,
                statistics);
    }

    /** 同一租户同一周期重复请求要得到同一个 id：客户端用它做去重。 */
    private static UUID deterministicId(String seed) {
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
    }

    /** 暴露给单测：把某天的结果固定到 UTC 零点。 */
    static OffsetDateTime startOfDay(LocalDate day) {
        return day.atStartOfDay(ZoneOffset.UTC).toOffsetDateTime();
    }
}
