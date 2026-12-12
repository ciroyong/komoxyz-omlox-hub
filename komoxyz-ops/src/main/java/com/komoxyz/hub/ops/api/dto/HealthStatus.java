package com.komoxyz.hub.ops.api.dto;

import java.time.OffsetDateTime;

/**
 * {@code GET /health} 的响应。
 *
 * <p>规范这里只声明 {@code type: object}，没有字段，所以本实现给出一个最小但可用的
 * 业务健康快照：{@code status} + 时间 + 数据源/zone 计数。它与 actuator 的
 * {@code /actuator/health} 完全是两回事——后者供容器探针，前者是 omlox 语义的运维面。
 */
public record HealthStatus(
        String status,
        OffsetDateTime date,
        long sources,
        long zones,
        long uptime) {
}
