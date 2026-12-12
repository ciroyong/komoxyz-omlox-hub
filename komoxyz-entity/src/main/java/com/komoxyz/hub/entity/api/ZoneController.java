package com.komoxyz.hub.entity.api;

import com.komoxyz.hub.common.api.ApiPaths;
import com.komoxyz.hub.common.crs.CrsService;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.creation.CreationParameters;
import com.komoxyz.hub.common.model.entity.Fence;
import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.geo.FenceRegion;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.common.model.geo.Polygon;
import com.komoxyz.hub.common.model.location.SimpleTransform;
import com.komoxyz.hub.common.model.patch.JsonPatch;
import com.komoxyz.hub.entity.service.EntityService;
import com.komoxyz.hub.entity.service.support.Caller;
import com.komoxyz.hub.entity.service.support.CreationParametersResolver;
import com.komoxyz.hub.entity.domain.CanonicalDocumentMapper;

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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;
import java.util.UUID;

/**
 * {@code /api/v1/zones} —— 标定域 CRUD 与三个特殊操作。
 *
 * <p>{@code GET /zones?foreign_id=...} 必须返回<b>单个对象</b>而不是数组（规范如此）。
 * 前端若按数组解析会在切换租户时立刻炸，反之亦然 —— 这是最容易"顺手统一"坏掉的地方。
 */
@RestController
@RequestMapping(ApiPaths.ZONES)
public class ZoneController {

    private final EntityService<Zone> service;
    private final EntityService<Fence> fences;
    private final CanonicalDocumentMapper mapper;
    private final CrsService crsService;
    private final CreationParametersResolver resolver;

    public ZoneController(EntityService<Zone> service, EntityService<Fence> fences,
                          CanonicalDocumentMapper mapper, CrsService crsService,
                          CreationParametersResolver resolver) {
        this.service = service;
        this.fences = fences;
        this.mapper = mapper;
        this.crsService = crsService;
        this.resolver = resolver;
    }

    @GetMapping("/summary")
    public List<Zone> summary() {
        return service.findAll();
    }

    @GetMapping
    public ResponseEntity<?> all(@RequestParam(name = "foreign_id", required = false) String foreignId) {
        if (foreignId == null) {
            return ResponseEntity.ok(service.findAll());
        }
        Zone zone = service.findOneByField("foreign_id", foreignId)
                .orElseThrow(() -> HubException.notFound("zone with foreign_id " + foreignId + " does not exist"));
        return ResponseEntity.ok(zone);
    }

    @PostMapping
    public ResponseEntity<Zone> create(@Valid @RequestBody Zone zone,
                                       @RequestHeader(name = "X-Subject", required = false) String subject,
                                       @RequestHeader(name = "X-Role", required = false) String role) {
        Zone saved = service.create(zone, Caller.of(subject, role));
        return ResponseEntity.created(URI.create(ApiPaths.ZONES + "/" + saved.id())).body(saved);
    }

    /** ⚠️ 清空全部 zone：规范原文如此，权限与审计在 Service 层。 */
    @DeleteMapping
    public ResponseEntity<Void> deleteAll(@RequestHeader(name = "X-Subject", required = false) String subject,
                                          @RequestHeader(name = "X-Role", required = false) String role) {
        service.deleteAll(Caller.of(subject, role));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{zoneId}")
    public Zone get(@PathVariable UUID zoneId) {
        return service.get(zoneId.toString());
    }

    /**
     * 把 {@code CreationParameters} 里的 local 几何搬到 WGS84，返回<b>未落库</b>的最小 zone。
     *
     * <p>与 {@code GET /{zoneId}/createfence} 一样是纯计算：规范的成功码是 200 而不是 201，
     * 客户端拿到结果后再 {@code POST /zones} 才是创建。
     *
     * @param subdivide 是否把每段按 {@value CreationParametersResolver#MAX_SEGMENT_METERS} 米细分
     */
    @PutMapping("/fromlocal")
    public Zone fromLocal(@Valid @RequestBody CreationParameters parameters,
                          @RequestParam(name = "subdivide", defaultValue = "false") boolean subdivide) {
        return resolver.zone(parameters, subdivide);
    }

    @PutMapping("/{zoneId}")
    public Zone replace(@PathVariable UUID zoneId,
                        @Valid @RequestBody Zone zone,
                        @RequestHeader(name = "X-Subject", required = false) String subject,
                        @RequestHeader(name = "X-Role", required = false) String role) {
        return service.replace(zoneId.toString(), zone, Caller.of(subject, role));
    }

    @PatchMapping("/{zoneId}")
    public Zone patch(@PathVariable UUID zoneId,
                      @RequestBody List<JsonPatch> patches,
                      @RequestHeader(name = "X-Subject", required = false) String subject,
                      @RequestHeader(name = "X-Role", required = false) String role) {
        return service.patch(zoneId.toString(), patches, Caller.of(subject, role));
    }

    @DeleteMapping("/{zoneId}")
    public ResponseEntity<Void> delete(@PathVariable UUID zoneId,
                                       @RequestHeader(name = "X-Subject", required = false) String subject,
                                       @RequestHeader(name = "X-Role", required = false) String role) {
        service.delete(zoneId.toString(), Caller.of(subject, role));
        return ResponseEntity.noContent().build();
    }

    /**
     * 双向变换：{@code crs=local} → 输出 WGS84；{@code crs=EPSG:*} → 输出 local。
     *
     * <p>注意缺省 crs 是 local（不是 EPSG:4326）—— 与 Location 的缺省一致。
     */
    @PutMapping("/{zoneId}/transform")
    public SimpleTransform transform(@PathVariable UUID zoneId, @Valid @RequestBody SimpleTransform request) {
        Zone zone = service.get(zoneId.toString());
        boolean toGeographic = request.crs() == null || request.crs().isBlank()
                || "local".equalsIgnoreCase(request.crs());
        if (toGeographic) {
            Point wgs84 = crsService.toWgs84(request.position(), "local", zone);
            return new SimpleTransform(wgs84, zoneId.toString(), "EPSG:4326");
        }
        Point wgs84 = crsService.toWgs84(request.position(), request.crs(), zone);
        Point local = crsService.toLocal(wgs84, zone);
        return new SimpleTransform(local, zoneId.toString(), "local");
    }

    /**
     * 在指定 zone 下创建围栏：路径里的 zone 优先，body 里的 {@code zone_id} 被覆盖
     * —— 否则会出现"围栏挂在 A 的路径下、却标着 B 的 zone"。
     */
    @PostMapping("/{zoneId}/fence")
    public ResponseEntity<Fence> createFence(@PathVariable UUID zoneId,
                                             @Valid @RequestBody Fence fence,
                                             @RequestHeader(name = "X-Subject", required = false) String subject,
                                             @RequestHeader(name = "X-Role", required = false) String role) {
        service.get(zoneId.toString());
        Fence forced = mapper.withField(fence, "zone_id", zoneId, Fence.class);
        Fence saved = fences.create(forced, Caller.of(subject, role));
        return ResponseEntity.created(URI.create(ApiPaths.FENCES + "/" + saved.id())).body(saved);
    }

    /**
     * 用 zone 的可用几何生成围栏<b>草稿</b>，不落库、不发广播。
     */
    @GetMapping("/{zoneId}/createfence")
    public Fence createFence(@PathVariable UUID zoneId) {
        Zone zone = service.get(zoneId.toString());
        if (zone.position() != null && zone.radius() != null) {
            boolean local = zone.needsTransformation();
            return new Fence(null, new FenceRegion.PointRegion(zone.position()), zone.radius(), null, zone.floor(),
                    null, zone.name(), null, null, null, null, null, null, null,
                    local ? "local" : "EPSG:4326",
                    local ? zone.id() : null,
                    null, null);
        }
        if (zone.groundControlPoints() != null && !zone.groundControlPoints().isEmpty()) {
            double minLon = Double.POSITIVE_INFINITY;
            double minLat = Double.POSITIVE_INFINITY;
            double maxLon = Double.NEGATIVE_INFINITY;
            double maxLat = Double.NEGATIVE_INFINITY;
            for (double[] point : zone.groundControlPoints()) {
                minLon = Math.min(minLon, point[0]);
                minLat = Math.min(minLat, point[1]);
                maxLon = Math.max(maxLon, point[0]);
                maxLat = Math.max(maxLat, point[1]);
            }
            // GeoJSON 要求环闭合：首尾顶点相同
            double[][][] rings = {{
                    {minLon, minLat}, {maxLon, minLat}, {maxLon, maxLat}, {minLon, maxLat}, {minLon, minLat}
            }};
            return new Fence(null, new FenceRegion.PolygonRegion(new Polygon(Polygon.TYPE, rings)), null, null,
                    zone.floor(), null, zone.name(), null, null, null, null, null, null, null,
                    "EPSG:4326", null, null, null);
        }
        throw HubException.unprocessable("zone " + zoneId + " has neither position+radius nor ground_control_points");
    }
}
