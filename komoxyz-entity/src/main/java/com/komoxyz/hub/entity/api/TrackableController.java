package com.komoxyz.hub.entity.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.komoxyz.hub.common.api.ApiPaths;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.entity.LocationProvider;
import com.komoxyz.hub.common.model.entity.Trackable;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.common.model.geo.Polygon;
import com.komoxyz.hub.common.model.location.Location;
import com.komoxyz.hub.common.model.location.TrackableMotion;
import com.komoxyz.hub.common.model.patch.JsonPatch;
import com.komoxyz.hub.entity.service.EntityService;
import com.komoxyz.hub.entity.service.support.Caller;
import com.komoxyz.hub.entity.service.support.LatestLocationReader;
import com.komoxyz.hub.entity.service.support.SensorReader;

import jakarta.validation.Valid;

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
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * {@code /api/v1/trackables} —— 被追踪对象 CRUD + 最新态读取。
 *
 * <p>位置与传感器都来自 ingest 的产物（Redis），本模块不加工：位置只做"按 provider 顺序取第一个有值的"，
 * sensors 原样透传。历史序列（{@code /locations}）要查 PG 分区表，归 history 模块。
 */
@RestController
@RequestMapping(ApiPaths.TRACKABLES)
public class TrackableController {

    private static final int POLYGON_SEGMENTS = 32;

    private final EntityService<Trackable> service;
    private final EntityService<LocationProvider> providers;
    private final LatestLocationReader locations;
    private final SensorReader sensorReader;

    public TrackableController(EntityService<Trackable> service,
                               EntityService<LocationProvider> providers,
                               LatestLocationReader locations,
                               SensorReader sensorReader) {
        this.service = service;
        this.providers = providers;
        this.locations = locations;
        this.sensorReader = sensorReader;
    }

    @GetMapping("/summary")
    public List<Trackable> summary() {
        return service.findAll();
    }

    @GetMapping
    public List<Trackable> all() {
        return service.findAll();
    }

    @PostMapping
    public ResponseEntity<Trackable> create(@Valid @RequestBody Trackable trackable,
                                            @RequestHeader(name = "X-Subject", required = false) String subject,
                                            @RequestHeader(name = "X-Role", required = false) String role) {
        Trackable saved = service.create(trackable, Caller.of(subject, role));
        return ResponseEntity.created(URI.create(ApiPaths.TRACKABLES + "/" + saved.id())).body(saved);
    }

    @DeleteMapping
    public ResponseEntity<Void> deleteAll(@RequestHeader(name = "X-Subject", required = false) String subject,
                                          @RequestHeader(name = "X-Role", required = false) String role) {
        service.deleteAll(Caller.of(subject, role));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{trackableId}")
    public Trackable get(@PathVariable UUID trackableId) {
        return service.get(trackableId.toString());
    }

    @PutMapping("/{trackableId}")
    public Trackable replace(@PathVariable UUID trackableId,
                             @Valid @RequestBody Trackable trackable,
                             @RequestHeader(name = "X-Subject", required = false) String subject,
                             @RequestHeader(name = "X-Role", required = false) String role) {
        return service.replace(trackableId.toString(), trackable, Caller.of(subject, role));
    }

    @PatchMapping("/{trackableId}")
    public Trackable patch(@PathVariable UUID trackableId,
                           @RequestBody List<JsonPatch> patches,
                           @RequestHeader(name = "X-Subject", required = false) String subject,
                           @RequestHeader(name = "X-Role", required = false) String role) {
        return service.patch(trackableId.toString(), patches, Caller.of(subject, role));
    }

    @DeleteMapping("/{trackableId}")
    public ResponseEntity<Void> delete(@PathVariable UUID trackableId,
                                       @RequestHeader(name = "X-Subject", required = false) String subject,
                                       @RequestHeader(name = "X-Role", required = false) String role) {
        service.delete(trackableId.toString(), Caller.of(subject, role));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{trackableId}/location")
    public Location location(@PathVariable UUID trackableId) {
        Trackable trackable = service.get(trackableId.toString());
        return latestLocation(trackable)
                .orElseThrow(() -> HubException.notFound("no location known for trackable " + trackableId));
    }

    /**
     * 位置 + 形状。没有显式 {@code geometry} 但有 {@code radius} 时，用最新位置生成正多边形圆
     * —— 这是碰撞检测需要的形状，不是把半径当成围栏。
     */
    @GetMapping("/{trackableId}/motion")
    public TrackableMotion motion(@PathVariable UUID trackableId) {
        Trackable trackable = service.get(trackableId.toString());
        Location location = latestLocation(trackable)
                .orElseThrow(() -> HubException.notFound("no location known for trackable " + trackableId));
        return motionOf(trackable, location);
    }

    @GetMapping("/motions")
    public List<TrackableMotion> motions() {
        List<TrackableMotion> motions = new ArrayList<>();
        for (Trackable trackable : service.findAll()) {
            latestLocation(trackable).ifPresent(location -> motions.add(motionOf(trackable, location)));
        }
        return motions;
    }

    /**
     * sensor 数据是 {@code AnyType}：原样透传，不解析、不建模。
     *
     * <p>每个 provider <b>先读 Redis 快照、再回落档案</b>：刚上报的 sensors 只存在于 Redis
     * （ingest 写 {@code provider:sensors:*}），只读档案会拿到旧值或 null，
     * 表现为“上报成功但 trackable 读不到”。顺序与 {@code locationProviders} 一致，不去重。
     */
    @GetMapping("/{trackableId}/sensors")
    public List<JsonNode> sensors(@PathVariable UUID trackableId) {
        Trackable trackable = service.get(trackableId.toString());
        if (trackable.locationProviders() == null) {
            return List.of();
        }
        List<JsonNode> result = new ArrayList<>();
        for (String providerId : trackable.locationProviders()) {
            sensorReader.read(providerId)
                    .or(() -> providers.findOneByField("id", providerId).map(LocationProvider::sensors))
                    .ifPresent(result::add);
        }
        return result;
    }

    private Optional<Location> latestLocation(Trackable trackable) {
        if (trackable.locationProviders() == null) {
            return Optional.empty();
        }
        for (String providerId : trackable.locationProviders()) {
            Optional<Location> location = locations.latest(providerId);
            if (location.isPresent()) {
                return location;
            }
        }
        return Optional.empty();
    }

    private static TrackableMotion motionOf(Trackable trackable, Location location) {
        Polygon geometry = trackable.geometry();
        if (geometry == null && trackable.radius() != null && trackable.radius() > 0) {
            geometry = circle(location.position(), trackable.radius());
        }
        return new TrackableMotion(trackable.id(), trackable.name(), trackable.extrusion(),
                geometry, location, trackable.properties());
    }

    /** 把"半径（米）"转成 WGS84 多边形：先用米换度，再按纬度做经度修正。 */
    private static Polygon circle(Point center, double radiusMeters) {
        double[][][] rings = new double[1][POLYGON_SEGMENTS + 1][2];
        double lonScale = Math.cos(Math.toRadians(center.y()));
        for (int i = 0; i <= POLYGON_SEGMENTS; i++) {
            double angle = 2 * Math.PI * i / POLYGON_SEGMENTS;
            double east = radiusMeters * Math.cos(angle);
            double north = radiusMeters * Math.sin(angle);
            rings[0][i][0] = center.x() + east / (111_320.0 * lonScale);
            rings[0][i][1] = center.y() + north / 110_540.0;
        }
        return new Polygon(Polygon.TYPE, rings);
    }
}
