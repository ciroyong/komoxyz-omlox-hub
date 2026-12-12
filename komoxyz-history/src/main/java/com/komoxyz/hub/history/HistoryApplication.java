package com.komoxyz.hub.history;

import com.komoxyz.hub.history.service.PartitionMaintenanceService;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;

/**
 * 历史落库与查询服务入口。
 *
 * <p>唯一写 PostgreSQL 轨迹的模块。消费 {@code hub_location_normalized} 与
 * {@code hub_fence_event} 批量落 {@code location_history} / {@code fence_event}
 * （均按月分区），对外提供历史查询。
 *
 * <p>读路径务必带时间范围：分区表不带 {@code ts} 条件会退化成全分区扫描。
 */
@SpringBootApplication
public class HistoryApplication {

    private final PartitionMaintenanceService maintenance;

    public HistoryApplication(PartitionMaintenanceService maintenance) {
        this.maintenance = maintenance;
    }

    public static void main(String[] args) {
        SpringApplication.run(HistoryApplication.class, args);
    }

    /**
     * 启动即建分区。
     *
     * <p>{@code @Scheduled} 的首次触达可能在数小时后（每天 00:05），而分区表没有默认分区：
     * 这段时间内任何落在未建月份的实际写入（补传、回放、时钟偏移）都会整批失败。
     *
     * <p>失败<b>不中止启动</b>：{@link PartitionMaintenanceService#maintain()} 内部已打 ERROR，
     * 服务能接消息比“干净地起不来”更有价值（查询路径不受影响）。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void ensurePartitionsOnStartup() {
        try {
            maintenance.maintain();
        } catch (RuntimeException e) {
            // 已由 PartitionMaintenanceService 记录，这里只避免启动流程报错
        }
    }
}
