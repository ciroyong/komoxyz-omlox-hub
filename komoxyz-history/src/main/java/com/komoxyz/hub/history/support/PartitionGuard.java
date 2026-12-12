package com.komoxyz.hub.history.support;

import com.komoxyz.hub.history.repository.MaintenanceMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 写入路径的「按需补分区」。
 *
 * <p><b>为什么必须有</b>：{@code location_history} / {@code fence_event} 都是无默认分区的
 * RANGE 分区表。定时任务只保证「现在往后的窗口」有分区，而补传、回放、设备时钟偏移
 * 都可能把 {@code ts} 写到窗口之外 —— 此时整批 INSERT 直接报
 * {@code no partition of relation ... found for row}，{@link com.komoxyz.hub.history.domain.BatchBuffer}
 * 重试 3 次后整批丢弃。等着人发现时数据已经没了。
 *
 * <p>做法是识别该错误后按失败批次的 {@code ts} 补建对应月份分区，再让调用方重试一次。
 * 补建走 DDL 函数 {@code ensure_monthly_partition}（内部先判存在），本类再加一层
 * 「(表, 月) 只做一次」的进程内去重，避免每批都去碰系统目录。
 *
 * <p>不在这里开事务：DDL 与失败的 INSERT 事务必须分开，否则回滚会把建好的分区一起撤掉。
 */
@Component
public class PartitionGuard {

    private static final Logger log = LoggerFactory.getLogger(PartitionGuard.class);

    /** PG 对「这一行没有任何分区可放」的报错原文（SQLState 23514）。 */
    private static final String MISSING_PARTITION = "no partition of relation";

    private final MaintenanceMapper mapper;

    /** 已确认存在的 (table, yyyy-MM)：只影响 DDL 调用频次，判断错也只是多建一次。 */
    private final Set<String> ensured = ConcurrentHashMap.newKeySet();

    public PartitionGuard(MaintenanceMapper mapper) {
        this.mapper = mapper;
    }

    /** 沿 cause 链找 PG 的缺分区错误（MyBatis 会把原始异常包好几层）。 */
    public static boolean isMissingPartition(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            String message = current.getMessage();
            if (message != null && message.contains(MISSING_PARTITION)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 为这批记录涉及的所有月份补建分区。
     *
     * @param table      父表名（{@code location_history} / {@code fence_event}）
     * @param timestamps 本批的 {@code ts}；null 会被忽略
     */
    public void ensureFor(String table, Collection<OffsetDateTime> timestamps) {
        Set<LocalDate> months = new LinkedHashSet<>();
        for (OffsetDateTime ts : timestamps) {
            if (ts != null) {
                // 分区边界按 UTC 月算（表定义即如此），不要用 JVM 本地时区，否则东八区月初会偏到上一个月。
                months.add(ts.withOffsetSameInstant(ZoneOffset.UTC).toLocalDate().withDayOfMonth(1));
            }
        }
        for (LocalDate month : months) {
            String key = table + '@' + month;
            if (!ensured.add(key)) {
                continue;
            }
            try {
                mapper.ensureMonthlyPartition(table, month);
                log.warn("created missing partition on demand: table={}, month={}", table, month);
            } catch (RuntimeException e) {
                ensured.remove(key);
                throw e;
            }
        }
    }
}
