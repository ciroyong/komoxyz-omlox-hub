package com.komoxyz.hub.geofence.sweep;

import com.komoxyz.hub.geofence.service.GeofenceService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 定时扫描确认窗口与静默超时。
 *
 * <p><b>为什么必须是定时器</b>：EXIT 依赖两种"没有下一条位置"的情况 ——
 * 设备关机/离场后不再上报（静默超时），以及 {@code exit_delay} 到点后本该退出。
 * 只靠位置驱动的话，围栏里会永远挂着一个已经离场的人；而"永远在里面"在业务上
 * 比"晚一秒退出"严重得多。
 *
 * <p>用 {@code fixedDelay} 而不是 {@code fixedRate}：扫描本身要读 Redis（每个
 * provider 一次 HGETALL + 一次 SCAN），比间隔慢时 fixedRate 会把任务堆积在调度队列里。
 */
@Component
public class FenceTimeoutSweeper {

    private static final Logger log = LoggerFactory.getLogger(FenceTimeoutSweeper.class);

    private final GeofenceService geofence;

    public FenceTimeoutSweeper(GeofenceService geofence) {
        this.geofence = geofence;
    }

    @Scheduled(fixedDelayString = "${komoxyz.geofence.sweep-interval-ms:1000}",
            initialDelayString = "${komoxyz.geofence.sweep-interval-ms:1000}")
    public void sweep() {
        try {
            geofence.sweepTimeouts();
        } catch (RuntimeException e) {
            // 调度线程抛异常会静默丢掉这一轮；这里明确记一条，下一轮继续
            log.warn("fence timeout sweep failed, will retry on next round: {}", e.getMessage(), e);
        }
    }
}
