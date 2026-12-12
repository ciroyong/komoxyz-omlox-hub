package com.komoxyz.hub.entity.api;

import com.komoxyz.hub.common.api.ApiPaths;
import com.komoxyz.hub.common.model.entity.Anchor;
import com.komoxyz.hub.common.model.patch.JsonPatch;
import com.komoxyz.hub.entity.service.EntityService;
import com.komoxyz.hub.entity.service.support.Caller;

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
import java.util.List;

/**
 * {@code /api/v1/anchors} —— 固定基站 CRUD。
 *
 * <p>{@code anchor_id} 是 <b>String</b>（MAC）。anchor 同时具备
 * {@code local_position} 与 {@code georeferenced_position} 时会自动成为所属 zone 的 GCP，
 * 这条推导在 common 的 {@code CrsService} 里完成，本模块只负责存。
 */
@RestController
@RequestMapping(ApiPaths.ANCHORS)
public class AnchorController {

    private final EntityService<Anchor> service;

    public AnchorController(EntityService<Anchor> service) {
        this.service = service;
    }

    @GetMapping("/summary")
    public List<Anchor> summary() {
        return service.findAll();
    }

    @GetMapping
    public List<Anchor> all() {
        return service.findAll();
    }

    @PostMapping
    public ResponseEntity<Anchor> create(@Valid @RequestBody Anchor anchor,
                                         @RequestHeader(name = "X-Subject", required = false) String subject,
                                         @RequestHeader(name = "X-Role", required = false) String role) {
        Anchor saved = service.create(anchor, Caller.of(subject, role));
        return ResponseEntity.created(URI.create(ApiPaths.ANCHORS + "/" + saved.id())).body(saved);
    }

    @DeleteMapping
    public ResponseEntity<Void> deleteAll(@RequestHeader(name = "X-Subject", required = false) String subject,
                                          @RequestHeader(name = "X-Role", required = false) String role) {
        service.deleteAll(Caller.of(subject, role));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{anchorId}")
    public Anchor get(@PathVariable String anchorId) {
        return service.get(anchorId);
    }

    @PutMapping("/{anchorId}")
    public Anchor replace(@PathVariable String anchorId,
                          @Valid @RequestBody Anchor anchor,
                          @RequestHeader(name = "X-Subject", required = false) String subject,
                          @RequestHeader(name = "X-Role", required = false) String role) {
        return service.replace(anchorId, anchor, Caller.of(subject, role));
    }

    @PatchMapping("/{anchorId}")
    public Anchor patch(@PathVariable String anchorId,
                        @RequestBody List<JsonPatch> patches,
                        @RequestHeader(name = "X-Subject", required = false) String subject,
                        @RequestHeader(name = "X-Role", required = false) String role) {
        return service.patch(anchorId, patches, Caller.of(subject, role));
    }

    @DeleteMapping("/{anchorId}")
    public ResponseEntity<Void> delete(@PathVariable String anchorId,
                                       @RequestHeader(name = "X-Subject", required = false) String subject,
                                       @RequestHeader(name = "X-Role", required = false) String role) {
        service.delete(anchorId, Caller.of(subject, role));
        return ResponseEntity.noContent().build();
    }
}
