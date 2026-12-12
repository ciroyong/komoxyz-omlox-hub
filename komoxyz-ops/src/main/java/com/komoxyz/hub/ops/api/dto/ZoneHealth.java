package com.komoxyz.hub.ops.api.dto;

import com.komoxyz.hub.common.enums.HealthSourceType;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * {@code GET /health/zones/{zone_id}} 的响应。
 *
 * <p>规范把这个端点的 schema 写成 {@code HealthSource}，但任务卡（T08 §3.3）明确要求
 * 额外返回标定质量 {@code calibration}——运维排障时"这个 zone 的 GCP 拟合残差多大"
 * 比"最后更新时间"更关键。{@code HealthSource} 是 record，无法挂附加字段，
 * 因此单 zone 端点用本 DTO（HealthSource 的字段 + calibration），summary 仍返回
 * 标准 {@link com.komoxyz.hub.common.model.ops.HealthSource}。差异已记入落地记录。
 *
 * @param numberOfUpdates 当前在该 zone 有热态位置的 provider 数（非累计更新次数，见落地记录）
 * @param calibration     {@code {residual_rms, control_points}}；非 GCP 或缺控制点时为空
 */
public record ZoneHealth(
        String id,
        HealthSourceType type,
        Long numberOfUpdates,
        OffsetDateTime lastUpdateReceived,
        Map<String, Object> calibration) {
}
