package com.komoxyz.hub.ops.repository;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * {@code usage_daily} 的只读查询。
 *
 * <p><b>不读 {@code location_history}</b>：那是几十亿行的月分区表，任何一个
 * {@code /stats/*} 请求去扫它都会把库拖垮。用量报表的全部口径都来自 history 模块
 * 预先按天汇总好的 {@code usage_daily}。这张表由 {@code UsageDailyService} 在落库时
 * 顺带累加，延迟与 flush 间隔（默认 1s）同量级。
 *
 * <p>没有分区表那样的强制时间范围：{@code usage_daily} 是普通表，行数 = 天数 × 租户数，
 * 全表也就几万行。但 {@code selectByMonth} 仍然按区间过滤，避免历史越积越多后变成全表扫描。
 */
@Mapper
public interface UsageDailyRepository {

    List<UsageDailyRow> selectAll();

    List<UsageDailyRow> selectByDay(@Param("day") LocalDate day);

    List<UsageDailyRow> selectByMonth(@Param("from") LocalDate from, @Param("to") LocalDate to);
}
