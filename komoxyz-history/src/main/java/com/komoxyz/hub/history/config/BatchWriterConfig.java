package com.komoxyz.hub.history.config;

import com.komoxyz.hub.history.domain.BatchBuffer;
import com.komoxyz.hub.history.domain.CollisionEventRecord;
import com.komoxyz.hub.history.domain.FenceEventRecord;
import com.komoxyz.hub.history.domain.LocationRecord;
import com.komoxyz.hub.history.service.CollisionEventService;
import com.komoxyz.hub.history.service.FenceEventService;
import com.komoxyz.hub.history.service.LocationHistoryService;
import com.komoxyz.hub.history.service.UsageDailyService;
import com.komoxyz.hub.history.support.PartitionGuard;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.function.Function;

/**
 * 攒批缓冲的装配。
 *
 * <p>每个缓冲一个常驻刷写线程：位置、围栏事件、碰撞事件各一条。合用一个队列会让事件
 * 被位置淹没 —— 事件量小两个数量级，低流量时要等位置攒够一批才跟着落库。
 *
 * <p><b>用量统计是旁路</b>：{@code usage_daily} 写失败只 WARN，不能把已经成功的
 * 轨迹写入变成失败（那会让 {@code BatchBuffer} 重试同一批数据，最终丢位置）。
 *
 * <p>{@code destroyMethod = "close"}：停机时先把队列排空再关数据源
 * （Spring 按依赖逆序销毁，缓冲依赖 service，所以先于连接池关闭）。
 */
@Configuration
public class BatchWriterConfig {

    private static final Logger log = LoggerFactory.getLogger(BatchWriterConfig.class);

    @Bean(destroyMethod = "close")
    public BatchBuffer<LocationRecord> locationBatchBuffer(HistoryProperties properties,
                                                           LocationHistoryService history,
                                                           UsageDailyService usage,
                                                           PartitionGuard partitions) {
        BatchBuffer<LocationRecord> buffer = new BatchBuffer<>(
                "location",
                properties.queueCapacity(),
                properties.batchSize(),
                properties.flushInterval(),
                batch -> {
                    insertWithPartitionRetry(partitions, "location_history", batch,
                            () -> history.insertBatch(batch), LocationRecord::getTs);
                    try {
                        usage.recordLocations(batch.size());
                    } catch (RuntimeException e) {
                        log.warn("usage_daily update failed for {} locations: {}", batch.size(), e.getMessage());
                    }
                });
        buffer.start();
        return buffer;
    }

    @Bean(destroyMethod = "close")
    public BatchBuffer<FenceEventRecord> fenceEventBatchBuffer(HistoryProperties properties,
                                                               FenceEventService events,
                                                               UsageDailyService usage,
                                                               PartitionGuard partitions) {
        BatchBuffer<FenceEventRecord> buffer = new BatchBuffer<>(
                "fence-event",
                properties.queueCapacity(),
                properties.batchSize(),
                properties.flushInterval(),
                batch -> {
                    insertWithPartitionRetry(partitions, "fence_event", batch,
                            () -> events.insertBatch(batch), FenceEventRecord::getTs);
                    try {
                        usage.recordFenceEvents(batch.size());
                    } catch (RuntimeException e) {
                        log.warn("usage_daily update failed for {} fence events: {}", batch.size(), e.getMessage());
                    }
                });
        buffer.start();
        return buffer;
    }

    @Bean(destroyMethod = "close")
    public BatchBuffer<CollisionEventRecord> collisionEventBatchBuffer(HistoryProperties properties,
                                                                      CollisionEventService events,
                                                                      UsageDailyService usage,
                                                                      PartitionGuard partitions) {
        BatchBuffer<CollisionEventRecord> buffer = new BatchBuffer<>(
                "collision-event",
                properties.queueCapacity(),
                properties.batchSize(),
                properties.flushInterval(),
                batch -> {
                    insertWithPartitionRetry(partitions, "collision_event", batch,
                            () -> events.insertBatch(batch), CollisionEventRecord::getTs);
                    try {
                        usage.recordCollisionEvents(batch.size());
                    } catch (RuntimeException e) {
                        log.warn("usage_daily update failed for {} collision events: {}", batch.size(), e.getMessage());
                    }
                });
        buffer.start();
        return buffer;
    }

    /**
     * 缺分区时补建并重试一次。
     *
     * <p>只重试「缺分区」这一种错误：其他失败（连接断、SQL bug）交给 {@link BatchBuffer}
     * 的 3 次退避重试，在这里再包一层只会放大重试风暴。
     */
    private static <T> void insertWithPartitionRetry(PartitionGuard partitions,
                                                     String table,
                                                     List<T> batch,
                                                     Runnable insert,
                                                     Function<T, OffsetDateTime> tsOf) {
        try {
            insert.run();
        } catch (RuntimeException e) {
            if (!PartitionGuard.isMissingPartition(e)) {
                throw e;
            }
            partitions.ensureFor(table, batch.stream().map(tsOf).toList());
            insert.run();
        }
    }
}
