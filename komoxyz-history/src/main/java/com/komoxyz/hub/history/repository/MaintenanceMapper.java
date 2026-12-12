package com.komoxyz.hub.history.repository;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;

/**
 * 分区维护（建未来分区 / 删过期分区）与跨实例互斥。
 *
 * <p>函数体在 {@code deploy/postgres-ddl.sql}：{@code ensure_future_partitions(int)}、
 * {@code drop_expired_partitions(interval, text[])}。这里只负责调用，不在 Java 里拼 DDL ——
 * 分区名、边界、{@code pg_inherits} 的判断都有并发与引号细节，放库里只维护一份。
 *
 * <p><b>advisory lock 必须和事务同连接</b>：会话级锁绑定在后端连接上，
 * 如果三条语句各用各的连接，锁住的是 A 连接、解锁的是 B 连接，等于没锁。
 */
@Mapper
public interface MaintenanceMapper {

    Boolean tryAdvisoryLock(@Param("key") long key);

    Boolean advisoryUnlock(@Param("key") long key);

    /**
     * PostgreSQL 函数返回 {@code void}：用 update 语义执行，不读结果列。
     *
     * @param months     向后建几个月（含当月）
     * @param backMonths 向前回填几个月（补传/回放的历史 ts 需要）
     */
    void ensureFuturePartitions(@Param("months") int months, @Param("backMonths") int backMonths);

    /**
     * 单月补建（写入路径遇到缺分区时按需调用）。
     *
     * @param table 父表名，必须是 regclass 才能解析的表（{@code location_history} 等）
     * @param month 该月内任意一天；函数内部会 date_trunc 到月初
     */
    void ensureMonthlyPartition(@Param("table") String table, @Param("month") LocalDate month);

    /**
     * @param retention 例如 {@code 90 days}
     * @param tablesCsv 例如 {@code location_history,fence_event}（函数内部转 text[]）
     * @return 被 DROP 的分区数
     */
    int dropExpiredPartitions(@Param("retention") String retention, @Param("tablesCsv") String tablesCsv);
}
