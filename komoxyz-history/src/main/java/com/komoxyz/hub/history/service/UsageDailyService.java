package com.komoxyz.hub.history.service;

import com.komoxyz.hub.history.config.HistoryProperties;
import com.komoxyz.hub.history.repository.UsageDailyMapper;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;

/**
 * 按天累加消费量（{@code usage_daily}）。
 *
 * <p>{@code REQUIRES_NEW} 是刻意的：用量统计失败<b>不能</b>回滚已经写进去的轨迹 ——
 * 那会让 {@code BatchBuffer} 不停重试同一批数据，最终因为"统计写不进去"而丢位置。
 * 统计是旁路，失败只 WARN（调用方负责），轨迹是主路。
 *
 * <p>日期用 UTC：{@code usage_daily.day} 是跨时区部署时的统一口径，
 * 用 JVM 默认时区会在东八区把 00:00–08:00 的用量算到前一天。
 */
@Service
public class UsageDailyService {

    private final UsageDailyMapper mapper;
    private final HistoryProperties properties;

    public UsageDailyService(UsageDailyMapper mapper, HistoryProperties properties) {
        this.mapper = mapper;
        this.properties = properties;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class, timeout = 10)
    public void recordLocations(long count) {
        if (count <= 0) {
            return;
        }
        upsert(today(), count, 0L);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class, timeout = 10)
    public void recordFenceEvents(long count) {
        if (count <= 0) {
            return;
        }
        upsert(today(), 0L, count);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class, timeout = 10)
    public void recordCollisionEvents(long count) {
        if (count <= 0) {
            return;
        }
        mapper.upsertDaily(today(), properties.tenantId(), 0L, 0L, count, 0L, 0L, 0, 0, 0, BigDecimal.ZERO);
    }

    private void upsert(LocalDate day, long locationUpdates, long fenceEvents) {
        mapper.upsertDaily(day, properties.tenantId(),
                locationUpdates, fenceEvents,
                0L, 0L, 0L,
                0, 0, 0, BigDecimal.ZERO);
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }
}
