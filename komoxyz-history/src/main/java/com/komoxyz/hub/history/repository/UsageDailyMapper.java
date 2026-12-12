package com.komoxyz.hub.history.repository;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * {@code usage_daily} 的按天累加。{@code /stats/consumption/*}（T08）只读这里，
 * 不实时扫分区表。
 *
 * <p><b>流量型字段用 {@code +}，存量型字段用 {@code GREATEST}</b>：
 * 位置/围栏事件是"今天又发生了多少次"，而 zone/fence/trackable 数量是
 * "当前有多少" —— 后者用 {@code +} 会随每次上报无限增长。
 */
@Mapper
public interface UsageDailyMapper {

    /**
     * 传到这里的计数器是"本批的增量"；存量字段传 0 表示"本次没有变化"，
     * {@code GREATEST(旧值, 0)} 保持旧值不变。
     */
    int upsertDaily(@Param("day") LocalDate day,
                    @Param("tenantId") String tenantId,
                    @Param("locationUpdates") long locationUpdates,
                    @Param("fenceEvents") long fenceEvents,
                    @Param("collisionEvents") long collisionEvents,
                    @Param("proximityUpdates") long proximityUpdates,
                    @Param("trackableMotions") long trackableMotions,
                    @Param("zonesNo") int zonesNo,
                    @Param("fencesNo") int fencesNo,
                    @Param("trackablesNo") int trackablesNo,
                    @Param("zoneSqm") BigDecimal zoneSqm);
}
