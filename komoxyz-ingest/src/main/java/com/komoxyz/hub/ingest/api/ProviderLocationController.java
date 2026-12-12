package com.komoxyz.hub.ingest.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.komoxyz.hub.common.api.ApiPaths;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.entity.LocationProvider;
import com.komoxyz.hub.common.model.location.Location;
import com.komoxyz.hub.common.model.location.Proximity;
import com.komoxyz.hub.ingest.config.IngestProperties;
import com.komoxyz.hub.ingest.domain.IngestSource;
import com.komoxyz.hub.ingest.domain.LatestLocationStore;
import com.komoxyz.hub.ingest.domain.LocationPipeline;
import com.komoxyz.hub.ingest.repository.ProviderSnapshotRepository;
import com.komoxyz.hub.ingest.support.NormalizedLocationMapper;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 位置 / 接近 / 传感器的写入端点（omlox 的 provider 侧）。
 *
 * <p>写入一律返回 <b>204</b>：规范里这些是"已接收"，位置本身在
 * {@code GET /providers/locations}（entity 侧读 Redis）。返回 200 带 body
 * 会让标准客户端把它当成资源表示去解析。
 *
 * <p>{@code provider_id} 是 <b>String</b>（MAC / RFID TID），不是 UUID。
 * 路径里的 id 是权威值；body 里给了不同的值直接 400 —— 静默改写会让
 * "位置写到了哪台设备上"变成一件需要看日志才能确认的事。
 */
@RestController
@RequestMapping(ApiPaths.PROVIDERS)
public class ProviderLocationController {

    private final LocationPipeline pipeline;
    private final LatestLocationStore store;
    private final ProviderSnapshotRepository providers;
    private final NormalizedLocationMapper messages;
    private final IngestProperties properties;
    private final ObjectMapper mapper;

    public ProviderLocationController(LocationPipeline pipeline, LatestLocationStore store,
                                      ProviderSnapshotRepository providers, NormalizedLocationMapper messages,
                                      IngestProperties properties, ObjectMapper mapper) {
        this.pipeline = pipeline;
        this.store = store;
        this.providers = providers;
        this.messages = messages;
        this.properties = properties;
        this.mapper = mapper;
    }

    @PutMapping("/{providerId}/location")
    public ResponseEntity<Void> writeLocation(
            @PathVariable String providerId,
            @Valid @RequestBody Location location,
            @RequestParam(name = "force_location_update", required = false, defaultValue = "false") boolean force) {
        requireKnownProvider(providerId);
        pipeline.process(bind(providerId, location), IngestSource.REST, force);
        return ResponseEntity.noContent().build();
    }

    /**
     * 可选地要求 provider 档案已存在（{@code komoxyz.ingest.require-known-provider}，默认关）。
     *
     * <p><b>默认关的理由</b>：omlox 的 provider 可以直接上报位置而无需先建档
     * （即插即用），且位置写入是高频路径，每条都查一次快照会多一跳 IO。
     * 需要严格模式的部署（例如给未知 id 打 404 便于排错）再打开。
     *
     * <p>只校验单条写入；批量 {@code PUT /providers/locations} 不逐条查快照 ——
     * 批量本就是高吞吐路径，逐条查询会把 N 次网络往返变成 N 次 Mongo 读。
     */
    private void requireKnownProvider(String providerId) {
        if (!properties.requireKnownProvider()) {
            return;
        }
        if (providers.findById(providerId).isEmpty()) {
            throw HubException.notFound("provider not found: " + providerId);
        }
    }

    /** 批量写入：逐条过同一条管线，任何一条参数错误都会让整个请求 400（不做部分成功）。 */
    @PutMapping("/locations")
    public ResponseEntity<Void> writeLocations(@RequestBody List<@Valid Location> locations) {
        if (locations == null || locations.isEmpty()) {
            throw HubException.badRequest("locations MUST NOT be empty");
        }
        for (Location location : locations) {
            pipeline.process(location, IngestSource.REST, false);
        }
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{providerId}/location")
    public ResponseEntity<Void> clearLocation(@PathVariable String providerId) {
        store.deleteProvider(providerId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/locations")
    public ResponseEntity<Void> clearLocations() {
        store.deleteAll();
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{providerId}/proximity")
    public ResponseEntity<Void> writeProximity(@PathVariable String providerId,
                                               @Valid @RequestBody Proximity proximity) {
        pipeline.processProximity(bind(providerId, proximity));
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/proximities")
    public ResponseEntity<Void> writeProximities(@RequestBody List<@Valid Proximity> proximities) {
        if (proximities == null || proximities.isEmpty()) {
            throw HubException.badRequest("proximities MUST NOT be empty");
        }
        proximities.forEach(pipeline::processProximity);
        return ResponseEntity.noContent().build();
    }

    /**
     * 传感器上报：{@code AnyType}，<b>一个字节都不解析</b>。
     *
     * <p>不要把它建模成 POJO：sensors 的结构由厂商自定义，hub 的角色是仓库 + 转发。
     * 一旦这里开始"理解"它，升级一次厂商固件就要改 hub。
     */
    @PutMapping("/{providerId}/sensors")
    public ResponseEntity<Void> writeSensors(@PathVariable String providerId, @RequestBody JsonNode sensors) {
        String raw = sensors == null ? "null" : sensors.toString();
        store.saveSensors(providerId, raw, properties.sensorTtlSeconds());
        return ResponseEntity.noContent().build();
    }

    /**
     * 读回 sensors：先看 Redis（ingest 写入的实时值），再回落到实体快照。
     *
     * <p>两处都读是必要的：{@code PUT /providers/{id}/sensors} 写 Redis，
     * 而 {@code POST/PUT /providers/{id}} 里的 {@code sensors} 写在 Mongo。
     * 只读一处都会让"刚上报的值"或"建档时配的值"其中之一查不到。
     *
     * <p>严格模式（{@code require-known-provider}）下，两处都没有且档案不存在时返回 404：
     * 否则 204 会把"这个设备根本不存在"和"设备存在但没上报过"混成同一个响应。
     */
    @GetMapping("/{providerId}/sensors")
    public ResponseEntity<JsonNode> readSensors(@PathVariable String providerId) {
        String raw = store.findSensors(providerId);
        if (raw != null) {
            return ResponseEntity.ok(parse(raw));
        }
        Optional<LocationProvider> provider = providers.findById(providerId);
        if (provider.isEmpty()) {
            if (properties.requireKnownProvider()) {
                throw HubException.notFound("provider not found: " + providerId);
            }
            return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
        }
        return provider
                .map(LocationProvider::sensors)
                .filter(Objects::nonNull)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NO_CONTENT).build());
    }

    private Location bind(String providerId, Location location) {
        if (providerId == null || providerId.isBlank()) {
            throw HubException.badRequest("provider_id is required");
        }
        String bodyId = location.providerId();
        if (bodyId != null && !bodyId.isBlank() && !bodyId.equals(providerId)) {
            throw HubException.badRequest(
                    "provider_id in path (" + providerId + ") and body (" + bodyId + ") must match");
        }
        return messages.withProviderId(location, providerId);
    }

    private Proximity bind(String providerId, Proximity proximity) {
        if (providerId == null || providerId.isBlank()) {
            throw HubException.badRequest("provider_id is required");
        }
        String bodyId = proximity.providerId();
        if (bodyId != null && !bodyId.isBlank() && !bodyId.equals(providerId)) {
            throw HubException.badRequest(
                    "provider_id in path (" + providerId + ") and body (" + bodyId + ") must match");
        }
        return messages.withProviderId(proximity, providerId);
    }

    private JsonNode parse(String raw) {
        try {
            return mapper.readTree(raw);
        } catch (JsonProcessingException e) {
            // 存进去的是合法 JSON，读出来解析不了说明缓存被外部改坏了：当作不存在
            throw HubException.internal("stored sensors of this provider is not valid json");
        }
    }
}
