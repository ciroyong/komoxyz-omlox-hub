package com.komoxyz.hub.entity.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.komoxyz.hub.common.api.ApiPaths;
import com.komoxyz.hub.common.crs.CrsService;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.entity.LocationProvider;
import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.common.model.location.Location;
import com.komoxyz.hub.common.model.patch.JsonPatch;
import com.komoxyz.hub.entity.service.EntityService;
import com.komoxyz.hub.entity.service.support.Caller;
import com.komoxyz.hub.entity.service.support.LatestLocationReader;
import com.komoxyz.hub.entity.service.support.SensorReader;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code /api/v1/providers} —— 定位设备 CRUD + 最新位置/传感器读取。
 *
 * <p>{@code provider_id} 是 <b>String</b>（MAC / RFID TID），不是 UUID。
 * 位置<b>写入</b>（{@code PUT /providers/{id}/location} 等）在 ingest，不在这里。
 */
@RestController
@RequestMapping(ApiPaths.PROVIDERS)
public class ProviderController {

    private final EntityService<LocationProvider> service;
    private final EntityService<Zone> zones;
    private final LatestLocationReader locations;
    private final SensorReader sensorReader;
    private final CrsService crsService;
    private final ObjectMapper mapper;

    public ProviderController(EntityService<LocationProvider> service,
                              EntityService<Zone> zones,
                              LatestLocationReader locations,
                              SensorReader sensorReader,
                              CrsService crsService,
                              ObjectMapper mapper) {
        this.service = service;
        this.zones = zones;
        this.locations = locations;
        this.sensorReader = sensorReader;
        this.crsService = crsService;
        this.mapper = mapper;
    }

    @GetMapping("/summary")
    public List<LocationProvider> summary() {
        return service.findAll();
    }

    @GetMapping
    public List<LocationProvider> all() {
        return service.findAll();
    }

    @PostMapping
    public ResponseEntity<LocationProvider> create(@Valid @RequestBody LocationProvider provider,
                                                   @RequestHeader(name = "X-Subject", required = false) String subject,
                                                   @RequestHeader(name = "X-Role", required = false) String role) {
        LocationProvider saved = service.create(provider, Caller.of(subject, role));
        return ResponseEntity.created(URI.create(ApiPaths.PROVIDERS + "/" + saved.id())).body(saved);
    }

    @DeleteMapping
    public ResponseEntity<Void> deleteAll(@RequestHeader(name = "X-Subject", required = false) String subject,
                                          @RequestHeader(name = "X-Role", required = false) String role) {
        service.deleteAll(Caller.of(subject, role));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{providerId}")
    public LocationProvider get(@PathVariable String providerId) {
        return service.get(providerId);
    }

    @PutMapping("/{providerId}")
    public LocationProvider replace(@PathVariable String providerId,
                                    @Valid @RequestBody LocationProvider provider,
                                    @RequestHeader(name = "X-Subject", required = false) String subject,
                                    @RequestHeader(name = "X-Role", required = false) String role) {
        return service.replace(providerId, provider, Caller.of(subject, role));
    }

    @PatchMapping("/{providerId}")
    public LocationProvider patch(@PathVariable String providerId,
                                  @RequestBody List<JsonPatch> patches,
                                  @RequestHeader(name = "X-Subject", required = false) String subject,
                                  @RequestHeader(name = "X-Role", required = false) String role) {
        return service.patch(providerId, patches, Caller.of(subject, role));
    }

    @DeleteMapping("/{providerId}")
    public ResponseEntity<Void> delete(@PathVariable String providerId,
                                       @RequestHeader(name = "X-Subject", required = false) String subject,
                                       @RequestHeader(name = "X-Role", required = false) String role) {
        service.delete(providerId, Caller.of(subject, role));
        return ResponseEntity.noContent().build();
    }

    /**
     * sensors 是 {@code AnyType}：透传，不解包。
     *
     * <p>Redis 快照优先（ingest 每次上报即写），缺了才回落档案 —— 只读档案会让刚上报的
     * 传感器读不到旧值。
     */
    @GetMapping("/{providerId}/sensors")
    public ResponseEntity<JsonNode> sensors(@PathVariable String providerId) {
        JsonNode sensors = sensorReader.read(providerId)
                .orElseGet(() -> service.get(providerId).sensors());
        return sensors == null ? ResponseEntity.status(HttpStatus.NO_CONTENT).build() : ResponseEntity.ok(sensors);
    }

    /**
     * 单个 provider 的最新位置。
     *
     * <p>只读 Redis（{@code loc:latest:*}，ingest 的产物）；没有位置时 404，
     * 而不是返回 null 的 200 —— 客户端据状态码决定是否展示该设备。
     * 投影规则与 {@link #locations} 完全一致，避免两条路径的 crs/zone 行为漂移。
     */
    @GetMapping("/{providerId}/location")
    public Location location(@PathVariable String providerId,
                             @RequestParam(name = "crs", required = false) String crs,
                             @RequestParam(name = "zone_id", required = false) String zoneId) {
        Location location = locations.latest(providerId)
                .orElseThrow(() -> HubException.notFound("no location known for provider " + providerId));
        Zone zone = zoneId == null ? null : zones.get(zoneId);
        return project(location, crs, zoneId, zone);
    }

    /**
     * 全部 provider 的最新位置。
     *
     * <p>Redis 里的位置已经过 ingest 归一（WGS84），这里只做<b>输出投影</b>：
     * {@code zone_id} 优先（转 local），否则按 {@code crs} 投影。
     *
     * @param forceLocationUpdate 规范里的兼容参数，<b>本服务不重算</b>。
     *                            早期实现读 {@code loc:latest} 后重投 {@code hub_location_normalized}，
     *                            这条路既不触发 ingest 管线（那是<b>输入</b>侧，不是输出 topic），
     *                            又会让下游收到 timestamp 相同的重复位置 —— 移动事件会被重复计算。
     *                            真正要重算时请重新 {@code PUT /providers/{id}/location}。
     */
    @GetMapping("/locations")
    public List<Location> locations(@RequestParam(name = "crs", required = false) String crs,
                                    @RequestParam(name = "zone_id", required = false) String zoneId,
                                    @RequestParam(name = "force_location_update", required = false, defaultValue = "false")
                                    boolean forceLocationUpdate) {
        Zone zone = zoneId == null ? null : zones.get(zoneId);
        List<Location> result = new ArrayList<>();
        for (LocationProvider provider : service.findAll()) {
            Location location = locations.latest(provider.id()).orElse(null);
            if (location == null) {
                continue;
            }
            result.add(project(location, crs, zoneId, zone));
        }
        return result;
    }

    private Location project(Location location, String crs, String zoneId, Zone zone) {
        if (zoneId == null && (crs == null || crs.isBlank())) {
            return location;
        }
        Point position = location.position();
        Point projected;
        String targetCrs;
        if (zoneId != null) {
            projected = crsService.toLocal(position, zone);
            targetCrs = "local";
        } else {
            projected = crsService.project(position, crs);
            targetCrs = crs;
        }
        ObjectNode node = mapper.valueToTree(location);
        node.set("position", mapper.valueToTree(projected));
        node.put("crs", targetCrs);
        return mapper.convertValue(node, Location.class);
    }
}
