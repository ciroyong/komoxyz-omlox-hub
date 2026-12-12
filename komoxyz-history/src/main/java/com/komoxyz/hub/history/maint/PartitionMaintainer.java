package com.komoxyz.hub.history.maint;

import com.komoxyz.hub.history.service.PartitionMaintenanceService;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 每天 00:05 的分区维护入口。
 *
 * <p>单独一个类只放 {@code @Scheduled}：调度器是"触发器"，{@code PartitionMaintenanceService}
 * 才是事务边界；合并会让 {@code @Transactional} 代理在自调用时失效
 * （同一个类里 {@code this.maintain()} 不经过代理，锁与事务都不会生效）。
 *
 * <p>异常在这里吞掉：{@code @Scheduled} 方法抛异常只会被日志记录，不会重试；
 * 而 {@code PartitionMaintenanceService} 已经打了 ERROR，再往上抛只会多一条无信息的堆栈。
 */
@Component
public class PartitionMaintainer {

    private final PartitionMaintenanceService maintenance;

    public PartitionMaintainer(PartitionMaintenanceService maintenance) {
        this.maintenance = maintenance;
    }

    @Scheduled(cron = "${komoxyz.history.partition-cron}")
    public void maintainPartitions() {
        maintenance.maintain();
    }
}
