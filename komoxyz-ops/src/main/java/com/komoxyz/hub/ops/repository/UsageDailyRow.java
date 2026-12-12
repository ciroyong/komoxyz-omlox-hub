package com.komoxyz.hub.ops.repository;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * {@code usage_daily} 的一行。
 *
 * <p>字段与表列一一对应，不做聚合——聚合口径放在 Service，便于单测直接用构造的行
 * 断言"summary 求和 / current 取当日 / 月报按日展开"三种语义。</p>
 *
 * @param locationUpdates    位置更新次数（流量型，跨天累加）
 * @param fenceEvents        围栏事件次数（进 + 出合并计数）
 * @param collisionEvents    碰撞事件次数
 * @param proximityUpdates   接近更新次数
 * @param trackableMotions   trackable 运动次数
 * @param zonesNo            当日存量 zone 数（存量型，取最大）
 * @param fencesNo           当日存量 fence 数
 * @param trackablesNo       当日存量 trackable 数
 * @param zoneSqm            当日 zone 覆盖面积
 */
public record UsageDailyRow(
        LocalDate day,
        String tenantId,
        long locationUpdates,
        long fenceEvents,
        long collisionEvents,
        long proximityUpdates,
        long trackableMotions,
        int zonesNo,
        int fencesNo,
        int trackablesNo,
        BigDecimal zoneSqm) {
}
