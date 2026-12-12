package com.komoxyz.hub.history.service;

import com.komoxyz.hub.history.config.HistoryProperties;
import com.komoxyz.hub.history.repository.MaintenanceMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 分区维护：建未来分区、DROP 过期分区。
 *
 * <p><b>为什么必须每天跑</b>：{@code location_history} 是无默认分区的 RANGE 分区表，
 * 到月的第一天如果下个月分区不存在，所有写入直接报
 * {@code no partition of relation "location_history" found for row} —— 历史落库整体停摆，
 * 而且是"到了那天才炸"的延迟故障。
 *
 * <p><b>为什么用 advisory lock</b>：多实例部署时每个实例都有自己的 {@code @Scheduled}，
 * 同时 {@code CREATE TABLE ... PARTITION OF} 会在 PG 目录上互相竞争（其中一个必然报
 * duplicate table 回滚）。{@code pg_try_advisory_lock} 让其他实例直接跳过，不排队、不重试。
 *
 * <p>锁是<b>会话级</b>的：整个方法必须在同一个事务里，否则 lock/unlock 落到不同连接上，
 * 锁永远不会释放（直到连接池回收那条连接）。
 */
@Service
public class PartitionMaintenanceService {

    private static final Logger log = LoggerFactory.getLogger(PartitionMaintenanceService.class);

    /** "komoxyz" 的 ASCII 十六进制，避免与其他系统的 advisory lock 撞 key。 */
    private static final long LOCK_KEY = 0x6B6F6D6F7879L;

    private final MaintenanceMapper mapper;
    private final HistoryProperties properties;

    public PartitionMaintenanceService(MaintenanceMapper mapper, HistoryProperties properties) {
        this.mapper = mapper;
        this.properties = properties;
    }

    @Transactional(rollbackFor = Exception.class, timeout = 120)
    public void maintain() {
        if (!Boolean.TRUE.equals(mapper.tryAdvisoryLock(LOCK_KEY))) {
            log.debug("partition maintenance skipped: another instance holds the advisory lock");
            return;
        }
        try {
            // 向后 2 个月（滚动窗口）+ 向前 1 个月（补传/回放的历史 ts 需要）
            mapper.ensureFuturePartitions(2, 1);

            int droppedLocations = mapper.dropExpiredPartitions(
                    properties.locationRetention(), "location_history");
            int droppedEvents = mapper.dropExpiredPartitions(
                    properties.eventRetention(), "fence_event");

            log.info("partition maintenance done: locations retention={} dropped={}, "
                            + "events retention={} dropped={}",
                    properties.locationRetention(), droppedLocations,
                    properties.eventRetention(), droppedEvents);
        } catch (RuntimeException e) {
            // 建分区失败必须显式 ERROR：否则要等下个月写入失败才发现
            log.error("partition maintenance failed, next month's writes may fail: {}", e.getMessage(), e);
            throw e;
        } finally {
            Boolean unlocked = mapper.advisoryUnlock(LOCK_KEY);
            if (!Boolean.TRUE.equals(unlocked)) {
                log.warn("advisory lock {} was not held at unlock time", LOCK_KEY);
            }
        }
    }
}
