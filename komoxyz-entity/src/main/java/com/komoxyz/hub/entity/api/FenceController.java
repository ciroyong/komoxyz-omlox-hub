package com.komoxyz.hub.entity.api;

import com.komoxyz.hub.common.api.ApiPaths;
import com.komoxyz.hub.common.model.creation.CreationParameters;
import com.komoxyz.hub.common.model.entity.Fence;
import com.komoxyz.hub.common.model.patch.JsonPatch;
import com.komoxyz.hub.entity.service.EntityService;
import com.komoxyz.hub.entity.service.support.Caller;
import com.komoxyz.hub.entity.service.support.CreationParametersResolver;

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
 * {@code /api/v1/fences} —— 有 ENTER/EXIT 事件的区域。
 *
 * <p>zone 表达不了房间/禁入区（它没有边界多边形），这类需求一律建 Fence。
 */
@RestController
@RequestMapping(ApiPaths.FENCES)
public class FenceController {

    private final EntityService<Fence> service;
    private final CreationParametersResolver resolver;

    public FenceController(EntityService<Fence> service, CreationParametersResolver resolver) {
        this.service = service;
        this.resolver = resolver;
    }

    @GetMapping("/summary")
    public List<Fence> summary() {
        return service.findAll();
    }

    /**
     * @param spatialQuery 规范参数：纯空间查询（忽略 zone 归属）。当前实现不做 zone 过滤，
     *                      因此该参数不改变结果；保留签名是为了不破坏标准客户端的参数校验。
     */
    @GetMapping
    public List<Fence> all(
            @RequestParam(name = "spatial_query", required = false, defaultValue = "false") boolean spatialQuery) {
        return service.findAll();
    }

    @PostMapping
    public ResponseEntity<Fence> create(@Valid @RequestBody Fence fence,
                                        @RequestHeader(name = "X-Subject", required = false) String subject,
                                        @RequestHeader(name = "X-Role", required = false) String role) {
        Fence saved = service.create(fence, Caller.of(subject, role));
        return ResponseEntity.created(URI.create(ApiPaths.FENCES + "/" + saved.id())).body(saved);
    }

    @DeleteMapping
    public ResponseEntity<Void> deleteAll(@RequestHeader(name = "X-Subject", required = false) String subject,
                                          @RequestHeader(name = "X-Role", required = false) String role) {
        service.deleteAll(Caller.of(subject, role));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{fenceId}")
    public Fence get(@PathVariable UUID fenceId) {
        return service.get(fenceId.toString());
    }

    /**
     * 把 {@code CreationParameters} 里的 local 几何搬到 WGS84，返回<b>未落库</b>的最小 fence。
     *
     * <p>三种组合：{@code local_reference+radius+zone_id}（圆心）、
     * {@code local_coordinates+global_reference}、{@code local_coordinates+zone_id}。
     * 输出的 {@code crs} 恒为 {@code EPSG:4326}。
     *
     * @param subdivide 是否把每段按 {@value CreationParametersResolver#MAX_SEGMENT_METERS} 米细分
     */
    @PutMapping("/fromlocal")
    public Fence fromLocal(@Valid @RequestBody CreationParameters parameters,
                           @RequestParam(name = "subdivide", defaultValue = "false") boolean subdivide) {
        return resolver.fence(parameters, subdivide);
    }

    @PutMapping("/{fenceId}")
    public Fence replace(@PathVariable UUID fenceId,
                         @Valid @RequestBody Fence fence,
                         @RequestHeader(name = "X-Subject", required = false) String subject,
                         @RequestHeader(name = "X-Role", required = false) String role) {
        return service.replace(fenceId.toString(), fence, Caller.of(subject, role));
    }

    @PatchMapping("/{fenceId}")
    public Fence patch(@PathVariable UUID fenceId,
                       @RequestBody List<JsonPatch> patches,
                       @RequestHeader(name = "X-Subject", required = false) String subject,
                       @RequestHeader(name = "X-Role", required = false) String role) {
        return service.patch(fenceId.toString(), patches, Caller.of(subject, role));
    }

    @DeleteMapping("/{fenceId}")
    public ResponseEntity<Void> delete(@PathVariable UUID fenceId,
                                       @RequestHeader(name = "X-Subject", required = false) String subject,
                                       @RequestHeader(name = "X-Role", required = false) String role) {
        service.delete(fenceId.toString(), Caller.of(subject, role));
        return ResponseEntity.noContent().build();
    }
}
