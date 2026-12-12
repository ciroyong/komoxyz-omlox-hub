package com.komoxyz.hub.geofence;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 围栏与碰撞服务入口。
 *
 * <p>必须按 {@code provider_id} 顺序消费 {@code hub_location_normalized}：
 * 围栏状态机有状态（当前所在围栏、容差计时器），乱序会让 ENTER/EXIT 事件错乱。
 *
 * <p>{@code @EnableScheduling} 只为 {@code FenceTimeoutSweeper}：EXIT(TIMEOUT)
 * 与到期的确认窗口没有位置消息可以触发，只能靠定时扫描。
 */
@SpringBootApplication
@EnableScheduling
public class GeofenceApplication {

    public static void main(String[] args) {
        SpringApplication.run(GeofenceApplication.class, args);
    }
}
