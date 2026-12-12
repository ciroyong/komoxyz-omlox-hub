package com.komoxyz.hub.ops.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.komoxyz.hub.common.api.ApiPaths;
import com.komoxyz.hub.ops.service.CiscoAdapterService;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 第三方适配器（规范 Adapters 组）：Cisco CMX webhook。
 *
 * <p>POST 与 PUT 行为一致：CMX 10.6+ 的 webhook 按配置可能发任一种，规范两个都要求。
 *
 * <p>整体恒为 <b>204</b>：单条数据坏掉只跳过该条（详见 {@link CiscoAdapterService}），
 * 上游 CMX 收到 4xx 会反复重投整批，反而制造更多重复。
 * 只有"整批都无法定位"（缺 {@code zone_id} / zone 不存在）才 4xx。
 */
@RestController
@RequestMapping(ApiPaths.ADAPTERS)
public class AdapterController {

    private final CiscoAdapterService cisco;

    public AdapterController(CiscoAdapterService cisco) {
        this.cisco = cisco;
    }

    @PostMapping("/cisco/locations")
    public ResponseEntity<Void> post(@RequestParam(name = "zone_id", required = false) String zoneId,
                                     @RequestBody JsonNode body) {
        cisco.ingest(body, zoneId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/cisco/locations")
    public ResponseEntity<Void> put(@RequestParam(name = "zone_id", required = false) String zoneId,
                                    @RequestBody JsonNode body) {
        cisco.ingest(body, zoneId);
        return ResponseEntity.noContent().build();
    }
}
