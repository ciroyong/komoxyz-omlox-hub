package com.komoxyz.hub.ops.api;

import com.komoxyz.hub.common.api.ApiPaths;
import com.komoxyz.hub.common.model.ops.HealthSource;
import com.komoxyz.hub.common.model.ops.HealthSystem;
import com.komoxyz.hub.common.model.ops.HealthWs;
import com.komoxyz.hub.ops.api.dto.HealthStatus;
import com.komoxyz.hub.ops.api.dto.ZoneHealth;
import com.komoxyz.hub.ops.service.HealthService;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 业务健康面（规范 Health 组）。
 *
 * <p>与 {@code /actuator/health} 完全是两回事：actuator 供容器探针做存活判定，
 * 这里回答的是"位置链路还活着吗、哪些 zone 的标定漂了、WS 上有多少订阅"。
 * 把两者混用会让一次 K8s 探针触发全量 Mongo/Redis 统计。
 *
 * <p>路径参数按规范命名为 {@code source_id} / {@code zone_id}，不要写成驼峰 ——
 * 路径名不影响解析，但 {@code /actuator/mappings} 是验收依据，需与规范逐字对应。
 */
@RestController
@RequestMapping(ApiPaths.HEALTH)
public class HealthController {

    private final HealthService service;

    public HealthController(HealthService service) {
        this.service = service;
    }

    @GetMapping
    public HealthStatus health() {
        return service.health();
    }

    @GetMapping("/sources/summary")
    public List<HealthSource> sourceSummary() {
        return service.sourceSummary();
    }

    @GetMapping("/sources/{source_id}")
    public HealthSource source(@PathVariable("source_id") String sourceId) {
        return service.source(sourceId);
    }

    @GetMapping("/system")
    public HealthSystem system() {
        return service.system();
    }

    @GetMapping("/ws")
    public HealthWs ws() {
        return service.ws();
    }

    @GetMapping("/zones/summary")
    public List<HealthSource> zoneSummary() {
        return service.zoneSummary();
    }

    /**
     * 单 zone 健康。规范 schema 是 {@code HealthSource}，本实现返回扩展后的
     * {@link ZoneHealth}（多一个 {@code calibration}）：卡片明确要求带 GCP 残差，
     * 这是现场判断"标定是否漂移"的唯一入口。字段是超集，标准客户端按 HealthSource 解析不受影响。
     */
    @GetMapping("/zones/{zone_id}")
    public ZoneHealth zone(@PathVariable("zone_id") String zoneId) {
        return service.zone(zoneId);
    }
}
