package com.komoxyz.hub.history.domain.dto;

import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.history.config.HistoryProperties;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * 历史查询的已解析参数（控制器 → service）。
 *
 * <p><b>时间范围是硬约束</b>：{@code location_history} 是按月的分区表，不带 {@code ts}
 * 条件时 PG 要么报错（没有默认分区）要么把每个分区都探一遍，查询耗时随月数线性增长。
 * 所以缺省值不是"不限"，而是最近 {@code default-window}（默认 24h）。
 *
 * <p>{@code limit} 有上限：spec 没有分页参数，不封顶时一个大租户能把服务内存打爆
 * （没有上限的 {@code LIMIT} 等价于"把整段历史读进堆"）。
 *
 * @param crs    目标投影；null 表示按 WGS84 返回（{@code position} 本身就是 4326）
 * @param zoneId 投影到 local 时使用的 zone；给了它就按 local 返回（与 entity 的约定一致）
 */
public record HistoryQuery(
        OffsetDateTime from,
        OffsetDateTime to,
        int limit,
        String crs,
        String zoneId) {

    public static HistoryQuery of(OffsetDateTime from, OffsetDateTime to, Integer limit,
                                  String crs, String zoneId, HistoryProperties properties) {
        OffsetDateTime resolvedTo = to != null ? to : OffsetDateTime.now(ZoneOffset.UTC);
        OffsetDateTime resolvedFrom = from != null ? from : resolvedTo.minus(properties.defaultWindow());
        if (!resolvedFrom.isBefore(resolvedTo)) {
            throw HubException.badRequest("from must be before to");
        }

        int defaultLimit = Math.max(1, properties.defaultLimit());
        int maxLimit = Math.max(defaultLimit, properties.maxLimit());
        int resolvedLimit = limit == null ? defaultLimit : limit;
        if (resolvedLimit < 1) {
            throw HubException.badRequest("limit must be >= 1");
        }
        return new HistoryQuery(resolvedFrom, resolvedTo, Math.min(resolvedLimit, maxLimit),
                blankToNull(crs), blankToNull(zoneId));
    }

    /** 是否需要 local 投影：显式 {@code crs=local} 或给了 {@code zone_id}。 */
    public boolean localProjection() {
        return zoneId != null || "local".equalsIgnoreCase(crs);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
